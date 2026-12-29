// SPDX-License-Identifier: Apache-2.0
#include "engine.h"

#include <algorithm>
#include <cerrno>
#include <cstring>
#include <dirent.h>
#include <fcntl.h>
#include <sys/ioctl.h>
#include <sys/stat.h>
#include <sstream>
#include <sys/statvfs.h>
#include <unistd.h>

#include "util.h"

namespace strand {

namespace {

// Applied actions survive a daemon restart here, so a crash or an update
// never leaves the device in a profile nobody can undo. Settings outlive a
// reboot too; sysfs writes don't, so those only count within the same boot.
const char* kJournal = "/data/misc/strand/journal";
// The chosen profile and per-app profiles
const char* kState = "/data/misc/strand/state";

std::string bootId() {
    std::string id;
    readLine("/proc/sys/kernel/random/boot_id", &id);
    return id;
}

std::string encode(const Applied& ap) {
    std::string s = std::to_string(ap.action.kind);
    for (auto& a : ap.action.args) s += "\t" + a;
    return s + "\t=" + ap.original;
}

bool decode(const std::string& line, Applied* ap) {
    std::vector<std::string> f;
    size_t start = 0;
    for (;;) {
        size_t tab = line.find('\t', start);
        f.push_back(line.substr(start, tab == std::string::npos ? std::string::npos : tab - start));
        if (tab == std::string::npos) break;
        start = tab + 1;
    }
    if (f.size() < 2 || f.back().empty() || f.back()[0] != '=') return false;
    int kind = atoi(f[0].c_str());
    if (kind < Action::Write || kind > Action::DeviceConfig) return false;
    ap->action.kind = static_cast<Action::Kind>(kind);
    ap->action.args.assign(f.begin() + 1, f.end() - 1);
    ap->original = f.back().substr(1);
    return true;
}

std::string freeBytes(const std::string& path) {
    struct statvfs st;
    if (statvfs(realPath(path).c_str(), &st)) return "?";
    return std::to_string((unsigned long long)st.f_bavail * st.f_frsize);
}

// "avg10=0.12" etc. from a /proc/pressure file, as "some_avg10 0.12" lines
void psiStats(const std::string& name, std::ostringstream& out) {
    std::string text;
    if (!readFile("/proc/pressure/" + name, &text)) return;
    std::istringstream in(text);
    std::string line;
    while (std::getline(in, line)) {
        auto w = split(line);
        if (w.empty()) continue;
        for (size_t i = 1; i < w.size(); i++) {
            size_t eq = w[i].find('=');
            if (eq == std::string::npos) continue;
            out << "psi_" << name << "_" << w[0] << "_" << w[i].substr(0, eq) << " "
                << w[i].substr(eq + 1) << "\n";
        }
    }
}

// Xiaomi touch feature device: ioctl number = command, buffer = {id, mode,
// value, ...}. Host tests use a plain file and get "mode value" lines.
enum { kTouchSet = 0, kTouchReset = 6 };
enum { kTouchGameMode = 0, kTouchEdgeFilter = 7, kTouchOrientation = 8 };

bool touchCmd(const std::string& dev, int cmd, int mode, int value) {
    std::string path = realPath(dev);
    struct stat st;
    if (!stat(path.c_str(), &st) && S_ISREG(st.st_mode)) {
        std::string line = std::to_string(cmd) + " " + std::to_string(mode) + " " +
                           std::to_string(value) + "\n";
        int fd = open(path.c_str(), O_WRONLY | O_APPEND | O_CLOEXEC);
        bool ok = fd >= 0 && write(fd, line.data(), line.size()) == (ssize_t)line.size();
        if (fd >= 0) close(fd);
        return ok;
    }
    int fd = open(path.c_str(), O_RDWR | O_CLOEXEC);
    if (fd < 0) {
        logw("touch %s: %s", dev.c_str(), strerror(errno));
        return false;
    }
    int buf[256] = {0, mode, value};
    int rc = ioctl(fd, _IO('T', cmd), buf);
    close(fd);
    if (rc < 0) logw("touch mode %d = %d: %s", mode, value, strerror(errno));
    return rc >= 0;
}

// The temp file of the thermal zone with this type, looked up once
std::string zonePath(const std::string& type) {
    static std::map<std::string, std::string> cache;
    auto it = cache.find(type);
    if (it != cache.end()) return it->second;
    std::string found;
    if (DIR* d = opendir(realPath("/sys/class/thermal").c_str())) {
        while (auto* e = readdir(d)) {
            if (!startsWith(e->d_name, "thermal_zone")) continue;
            std::string base = std::string("/sys/class/thermal/") + e->d_name, t;
            if (readLine(base + "/type", &t) && trim(t) == type) {
                found = base + "/temp";
                break;
            }
        }
        closedir(d);
    }
    cache[type] = found;
    return found;
}

}  // namespace

Engine::Engine(Config cfg) : cfg_(std::move(cfg)) {}

void Engine::start() {
    loadState();
    applyThread_ = std::thread(&Engine::applyLoop, this);
    maintThread_ = std::thread(&Engine::maintLoop, this);
}

void Engine::recoverJournal() {
    std::string text;
    if (!readFile(kJournal, &text) || text.empty()) return;
    std::istringstream in(text);
    std::string line, boot;
    std::getline(in, boot);
    const bool sameBoot = boot == bootId();
    std::vector<Applied> undo;
    while (std::getline(in, line)) {
        Applied ap;
        if (!decode(line, &ap)) continue;
        if (ap.action.kind == Action::Write && !sameBoot) continue;
        undo.push_back(ap);
    }
    logi("restoring %zu values left by the last run", undo.size());
    revertActions(&undo);
    writeOwnFile(kJournal, "");
}

void Engine::loadState() {
    std::string text;
    if (!readFile(kState, &text)) return;
    std::istringstream in(text);
    std::string line;
    std::lock_guard<std::mutex> lock(m_);
    while (std::getline(in, line)) {
        auto w = split(line);
        if (w.size() == 2 && w[0] == "profile" && cfg_.find(w[1])) userProfile_ = w[1];
        else if (w.size() == 2 && w[0] == "autogame") autoGame_ = w[1] == "1";
        else if (w.size() == 2 && w[0] == "game") games_.insert(w[1]);
        else if (w.size() == 3 && w[0] == "app" && cfg_.find(w[2])) appProfiles_[w[1]] = w[2];
        else if (w.size() == 3 && w[0] == "scene") appScenes_[w[1]] = w[2];
        else if (w.size() == 2 && w[0] == "touch") touchMode_ = w[1];
        else if (w.size() == 2 && w[0] == "touch_edge") touchEdge_ = atoi(w[1].c_str());
    }
    logi("state: profile %s, %zu app profiles", userProfile_.c_str(), appProfiles_.size());
}

void Engine::saveStateLocked() {
    std::string s = "profile " + userProfile_ + "\n";
    for (auto& [pkg, prof] : appProfiles_) s += "app " + pkg + " " + prof + "\n";
    s += std::string("autogame ") + (autoGame_ ? "1" : "0") + "\n";
    for (auto& g : games_) s += "game " + g + "\n";
    for (auto& [pkg, sc] : appScenes_) s += "scene " + pkg + " " + sc + "\n";
    s += "touch " + touchMode_ + "\ntouch_edge " + std::to_string(touchEdge_) + "\n";
    // Write a new file and rename it, so a crash never leaves half a state
    std::string tmp = std::string(kState) + ".new";
    int fd = open(realPath(tmp).c_str(), O_WRONLY | O_CREAT | O_TRUNC | O_CLOEXEC, 0600);
    if (fd < 0) {
        logw("save state: %s", strerror(errno));
        return;
    }
    bool ok = write(fd, s.data(), s.size()) == (ssize_t)s.size() && fsync(fd) == 0;
    close(fd);
    if (!ok || rename(realPath(tmp).c_str(), realPath(kState).c_str()))
        logw("save state failed: %s", strerror(errno));
}

void Engine::saveJournal() {
    // Called on the apply thread with m_ held
    std::string s = bootId() + "\n";
    for (auto& ap : profileUndo_) s += encode(ap) + "\n";
    for (auto& ap : pressureUndo_) s += encode(ap) + "\n";
    for (auto& ap : hotUndo_) s += encode(ap) + "\n";
    for (auto& ap : baseUndo_) s += encode(ap) + "\n";
    writeOwnFile(kJournal, s);
}

std::string Engine::effectiveLocked() {
    auto it = appProfiles_.find(topApp_);
    if (it != appProfiles_.end() && cfg_.find(it->second)) return it->second;
    if (autoGame_ && games_.count(topApp_) && cfg_.find("gaming")) return "gaming";
    return userProfile_;
}

std::string Engine::sceneLocked() {
    if (cfg_.sceneNode.empty()) return "";
    std::string name;
    const Profile* p = cfg_.find(effectiveLocked());
    if (p && !p->scene.empty()) {
        name = p->scene;
    } else {
        auto it = appScenes_.find(topApp_);
        if (it != appScenes_.end()) name = it->second;
        else if (games_.count(topApp_)) name = "game";
    }
    auto v = cfg_.scenes.find(name);
    if (v == cfg_.scenes.end()) v = cfg_.scenes.find("default");
    return v == cfg_.scenes.end() ? "" : v->second;
}

int Engine::touchGameLocked() {
    if (cfg_.touchDevice.empty()) return -1;
    if (touchMode_ == "all") return 1;
    return touchMode_ == "games" && games_.count(topApp_) ? 1 : 0;
}

bool Engine::featuresPendingLocked() {
    int game = touchGameLocked();
    return sceneLocked() != sceneApplied_ ||
           (game >= 0 && (game != touchGameApplied_ || rotation_ != rotationApplied_ ||
                          (game == 1 && touchEdge_ != touchEdgeApplied_)));
}

// Scene and touch, on the apply thread with the lock held (dropped while writing)
void Engine::applyFeatures(std::unique_lock<std::mutex>& lock) {
    const std::string scene = sceneLocked();
    const int game = touchGameLocked(), edge = touchEdge_, rot = rotation_;
    const int prevGame = touchGameApplied_, prevEdge = touchEdgeApplied_,
              prevRot = rotationApplied_;
    const bool sceneChange = scene != sceneApplied_;
    lock.unlock();
    if (sceneChange && !scene.empty()) {
        logi("thermal scene %s", scene.c_str());
        writeFile(cfg_.sceneNode, scene);
    }
    if (game >= 0) {
        const std::string& dev = cfg_.touchDevice;
        // The panel orientation steers the edge filter (which edges a palm
        // rests on); Android doesn't tell the touch controller itself.
        if (rot != prevRot) touchCmd(dev, kTouchSet, kTouchOrientation, rot);
        if (game != prevGame) {
            logi("touch game mode %d", game);
            touchCmd(dev, kTouchSet, kTouchGameMode, game);
        }
        if (game == 1 && edge >= 0 && (edge != prevEdge || game != prevGame))
            touchCmd(dev, kTouchSet, kTouchEdgeFilter, edge);
        if (game == 0 && prevGame == 1 && prevEdge >= 0)
            touchCmd(dev, kTouchReset, kTouchEdgeFilter, 0);
    }
    lock.lock();
    sceneApplied_ = scene;
    if (game >= 0) {
        touchGameApplied_ = game;
        rotationApplied_ = rot;
        touchEdgeApplied_ = game == 1 ? edge : -1;
    }
}

void Engine::setAppScenes(const std::string& scene, const std::vector<std::string>& pkgs) {
    std::lock_guard<std::mutex> lock(m_);
    for (auto& p : pkgs) appScenes_[p] = scene;
    saveStateLocked();
    applyCv_.notify_all();
}

void Engine::clearAppScenes() {
    std::lock_guard<std::mutex> lock(m_);
    appScenes_.clear();
    saveStateLocked();
    applyCv_.notify_all();
}

void Engine::setTouchMode(const std::string& mode) {
    std::lock_guard<std::mutex> lock(m_);
    touchMode_ = mode;
    saveStateLocked();
    applyCv_.notify_all();
}

void Engine::setTouchEdge(int level) {
    std::lock_guard<std::mutex> lock(m_);
    touchEdge_ = level;
    saveStateLocked();
    applyCv_.notify_all();
}

void Engine::setRotation(int rotation) {
    std::lock_guard<std::mutex> lock(m_);
    rotation_ = rotation & 3;
    applyCv_.notify_all();
}

bool Engine::quietLocked() {
    return games_.count(topApp_) > 0 || gpuHeavy_ || thermal_ >= cfg_.hotStatus;
}

void Engine::setThermal(int status) {
    std::lock_guard<std::mutex> lock(m_);
    thermal_ = status;
    applyCv_.notify_all();
}

bool Engine::quiet() {
    std::lock_guard<std::mutex> lock(m_);
    return quietLocked();
}

void Engine::setGames(const std::vector<std::string>& pkgs, bool add) {
    std::lock_guard<std::mutex> lock(m_);
    if (!add) games_.clear();
    games_.insert(pkgs.begin(), pkgs.end());
    saveStateLocked();
    applyCv_.notify_all();
}

void Engine::setAutoGame(bool on) {
    std::lock_guard<std::mutex> lock(m_);
    autoGame_ = on;
    saveStateLocked();
    applyCv_.notify_all();
}

void Engine::setUserProfile(const std::string& name) {
    std::lock_guard<std::mutex> lock(m_);
    userProfile_ = name;
    saveStateLocked();
    applyCv_.notify_all();
}

void Engine::setAppProfile(const std::string& pkg, const std::string& profile) {
    std::lock_guard<std::mutex> lock(m_);
    if (profile.empty()) appProfiles_.erase(pkg);
    else appProfiles_[pkg] = profile;
    saveStateLocked();
    applyCv_.notify_all();
}

void Engine::clearAppProfiles() {
    std::lock_guard<std::mutex> lock(m_);
    appProfiles_.clear();
    saveStateLocked();
    applyCv_.notify_all();
}

bool Engine::interesting(const std::string& pkg) {
    std::lock_guard<std::mutex> lock(m_);
    return appProfiles_.count(pkg) || games_.count(pkg) || appScenes_.count(pkg);
}

bool Engine::wantsTopApp() {
    std::lock_guard<std::mutex> lock(m_);
    return !appProfiles_.empty() || !games_.empty() || !appScenes_.empty() ||
           !cfg_.sceneNode.empty() || !cfg_.touchDevice.empty();
}

void Engine::onTopApp(const std::string& pkg) {
    std::lock_guard<std::mutex> lock(m_);
    if (pkg == topApp_) return;
    topApp_ = pkg;
    applyCv_.notify_all();
}

void Engine::onPressureEvent() {
    std::lock_guard<std::mutex> lock(m_);
    int64_t now = nowMs();
    pressureEvents_++;
    lastPressureMs_ = now;
    if (!pressureWanted_) {
        pressureWanted_ = true;
        applyCv_.notify_all();
    }
    // No compaction while a game or heavy GPU work runs: it stalls the allocating threads.
    if (!quietLocked() && (now - lastKickMs_ >= cfg_.kickIntervalSec * 1000LL || lastKickMs_ == 0)) {
        // Kicks like compact_memory block the writer until the kernel is
        // done, so they run on the apply thread.
        lastKickMs_ = now;
        kicks_++;
        kickPending_ = true;
        applyCv_.notify_all();
    }
}

void Engine::tick() {
    // Heavy GPU work: over the threshold for gpuBusySec, released 15 points below it
    int gpu = -1;
    if (!cfg_.gpuBusyPath.empty()) {
        std::string v;
        if (readLine(cfg_.gpuBusyPath, &v)) gpu = atoi(trim(v).c_str());
    }
    // Free space on /data, every 10 minutes
    {
        std::lock_guard<std::mutex> lock(m_);
        int64_t now = nowMs();
        if (!lastStorageCheckMs_ || now - lastStorageCheckMs_ >= 600000) {
            lastStorageCheckMs_ = now;
            struct statvfs st;
            if (!statvfs(realPath("/data").c_str(), &st) && st.f_blocks) {
                dataFreePct_ = (int)(100.0 * st.f_bavail / st.f_blocks);
                lowStorage_ = dataFreePct_ < cfg_.lowStoragePct;
            }
        }
    }
    std::lock_guard<std::mutex> lock(m_);
    if (gpu >= 0) {
        int64_t now = nowMs();
        if (gpu >= cfg_.gpuBusyPct) {
            if (!gpuBusySinceMs_) gpuBusySinceMs_ = now;
            if (now - gpuBusySinceMs_ >= cfg_.gpuBusySec * 1000LL) gpuHeavy_ = true;
        } else {
            gpuBusySinceMs_ = 0;
            if (gpu < cfg_.gpuBusyPct - 15) gpuHeavy_ = false;
        }
    }
    if (pressureWanted_ && nowMs() - lastPressureMs_ >= cfg_.calmSec * 1000LL) {
        pressureWanted_ = false;
        applyCv_.notify_all();
    }
}

void Engine::applyLoop() {
    // Settings, battery saver and DND go through system_server, which comes
    // up after strandd: undo the last run and apply nothing before boot.
    while (getProp("sys.boot_completed") != "1") sleep(1);
    recoverJournal();
    {
        std::vector<Applied> base = applyActions(cfg_.base);
        std::lock_guard<std::mutex> lock(m_);
        baseUndo_ = std::move(base);
        saveJournal();
    }

    std::unique_lock<std::mutex> lock(m_);
    for (;;) {
        applyCv_.wait(lock, [this] {
            return effectiveLocked() != appliedProfile_ || pressureWanted_ != pressureApplied_ ||
                   (thermal_ >= cfg_.hotStatus) != hotApplied_ || kickPending_ ||
                   featuresPendingLocked();
        });
        if (kickPending_) {
            kickPending_ = false;
            lock.unlock();
            for (auto& a : cfg_.pressure)
                if (a.kind == Action::Kick) writeFile(a.args[0], a.args[1]);
            lock.lock();
            continue;
        }
        if (effectiveLocked() == appliedProfile_ && pressureWanted_ == pressureApplied_ &&
            (thermal_ >= cfg_.hotStatus) == hotApplied_) {
            applyFeatures(lock);  // only the app in front changed
            continue;
        }
        const std::string want = effectiveLocked();
        const bool wantPressure = pressureWanted_;
        const bool wantHot = thermal_ >= cfg_.hotStatus;
        const Profile* p = cfg_.find(want);
        if (!p) {
            logw("unknown profile %s", want.c_str());
            p = cfg_.find("balanced");
        }
        const bool profileChange = p->name != appliedProfile_;

        // Pressure tweaks sit on top of the profile: take them off first so
        // each layer restores the values it found.
        // Overlays (pressure on top of hot on top of the profile) come off in
        // reverse order so each restores the values it found.
        std::vector<Applied> pUndo, prUndo, hUndo;
        std::swap(prUndo, pressureUndo_);
        std::swap(hUndo, hotUndo_);
        if (profileChange) std::swap(pUndo, profileUndo_);
        lock.unlock();

        revertActions(&prUndo);
        revertActions(&hUndo);
        if (profileChange) {
            revertActions(&pUndo);
            logi("profile %s", p->name.c_str());
            pUndo = applyActions(p->actions);
        }
        std::vector<Action> pressureWrites;
        for (auto& a : cfg_.pressure)
            if (a.kind != Action::Kick) pressureWrites.push_back(a);
        if (wantHot) hUndo = applyActions(cfg_.hot);
        if (wantPressure) prUndo = applyActions(pressureWrites);

        lock.lock();
        if (profileChange) {
            profileUndo_ = std::move(pUndo);
            appliedProfile_ = p->name;
        }
        pressureUndo_ = std::move(prUndo);
        pressureApplied_ = wantPressure;
        hotUndo_ = std::move(hUndo);
        hotApplied_ = wantHot;
        saveJournal();
        applyFeatures(lock);
    }
}

bool Engine::queue(Job job) {
    std::lock_guard<std::mutex> lock(m_);
    if (jobs_.size() >= 8) return false;
    stopMaint_ = false;
    jobs_.push_back(std::move(job));
    maintCv_.notify_all();
    return true;
}


void Engine::stopMaintenance() {
    std::lock_guard<std::mutex> lock(m_);
    stopMaint_ = true;
    jobs_.clear();
}

bool Engine::waitWhileQuiet() {
    for (;;) {
        {
            std::lock_guard<std::mutex> lock(m_);
            if (stopMaint_) return false;
            if (!quietLocked()) return true;
            maintState_ = "waiting: game or heavy GPU work in front";
        }
        sleep(5);
    }
}
bool Engine::queueClearCache() { return queue({Job::ClearCache}); }
bool Engine::queueOptimize() { return queue({Job::Optimize}); }

void Engine::maintLoop() {
    std::unique_lock<std::mutex> lock(m_);
    for (;;) {
        maintCv_.wait(lock, [this] { return !jobs_.empty(); });
        Job job = jobs_.front();
        jobs_.pop_front();
        lock.unlock();
        if (waitWhileQuiet()) runJob(job);
        lock.lock();
        maintState_ = "idle";
    }
}

void Engine::runJob(const Job& job) {
    auto state = [this](const std::string& s) {
        std::lock_guard<std::mutex> lock(m_);
        maintState_ = s;
    };
    auto done = [this](std::string* field, const std::string& s) {
        std::lock_guard<std::mutex> lock(m_);
        *field = s;
        logi("%s", s.c_str());
    };

    switch (job.kind) {
        case Job::ClearCache: {
            state("clearcache");
            std::string before = freeBytes("/data");
            // Asks for more free space than exists, so every app cache goes.
            int rc = cmd({"package", "trim-caches", "999999999999999"}, nullptr, 300);
            done(&lastClearCache_, "rc " + std::to_string(rc) + " free " + before + " -> " +
                                           freeBytes("/data"));
            break;
        }
        case Job::Optimize: {
            state("optimize");
            // ART's own background job, now: recompiles with the latest
            // profiles and drops code of removed apps, like it does daily
            std::string out;
            int rc = cmd({"package", "bg-dexopt-job"}, &out, 1800);
            done(&lastOptimize_, "rc " + std::to_string(rc));
            break;
        }
    }
}

std::string Engine::userProfile() {
    std::lock_guard<std::mutex> lock(m_);
    return userProfile_;
}

std::string Engine::status() {
    std::lock_guard<std::mutex> lock(m_);
    std::ostringstream o;
    o << "profile " << userProfile_ << "\n"
      << "effective " << appliedProfile_ << "\n"
      << "top_app " << (topApp_.empty() ? "-" : topApp_) << "\n"
      << "pressure " << (pressureApplied_ ? 1 : 0) << "\n"
      << "pressure_events " << pressureEvents_ << "\n"
      << "kicks " << kicks_ << "\n"
      << "maint " << maintState_ << "\n"
      << "last_clearcache " << lastClearCache_ << "\n"
      << "last_optimize " << lastOptimize_ << "\n"
      << "quiet " << (quietLocked() ? 1 : 0) << "\n"
      << "gpu_heavy " << (gpuHeavy_ ? 1 : 0) << "\n"
      << "autogame " << (autoGame_ ? 1 : 0) << "\n"
      << "games " << games_.size() << "\n"
      << "thermal " << thermal_ << "\n"
      << "hot " << (hotApplied_ ? 1 : 0) << "\n"
      << "game_in_front " << (games_.count(topApp_) ? 1 : 0) << "\n"
      << "scenes_supported " << (cfg_.sceneNode.empty() ? 0 : 1) << "\n"
      << "touch_supported " << (cfg_.touchDevice.empty() ? 0 : 1) << "\n"
      << "scene " << (sceneApplied_.empty() ? "-" : sceneApplied_) << "\n"
      << "touch_mode " << touchMode_ << "\n"
      << "touch_game " << touchGameApplied_ << "\n"
      << "touch_edge " << touchEdge_ << "\n"
      << "data_free_pct " << dataFreePct_ << "\n"
      << "low_storage " << (lowStorage_ ? 1 : 0) << "\n";
    return o.str();
}

std::string Engine::apps() {
    std::lock_guard<std::mutex> lock(m_);
    std::string s;
    for (auto& [pkg, prof] : appProfiles_) s += pkg + " " + prof + "\n";
    return s;
}

std::string Engine::stats() {
    std::ostringstream o;
    psiStats("memory", o);
    psiStats("cpu", o);
    psiStats("io", o);

    std::string text;
    if (readFile("/proc/meminfo", &text)) {
        std::istringstream in(text);
        std::string line;
        while (std::getline(in, line)) {
            auto w = split(line);
            if (w.size() < 2) continue;
            std::string k = w[0].substr(0, w[0].size() - 1);
            if (k == "MemTotal" || k == "MemAvailable" || k == "SwapTotal" || k == "SwapFree" ||
                k == "Cached")
                o << "mem_" << k << "_kb " << w[1] << "\n";
        }
    }
    // orig_data_size compr_data_size mem_used_total ...
    if (readLine("/sys/block/zram0/mm_stat", &text)) {
        auto w = split(text);
        if (w.size() >= 3)
            o << "zram_orig " << w[0] << "\nzram_compr " << w[1] << "\nzram_used " << w[2]
              << "\n";
    }
    // CPU load since the previous stats call, from /proc/stat
    if (readLine("/proc/stat", &text)) {
        auto w = split(text);
        if (w.size() >= 8 && w[0] == "cpu") {
            uint64_t v[7] = {0};
            for (int i = 0; i < 7; i++) v[i] = strtoull(w[i + 1].c_str(), nullptr, 10);
            uint64_t idle = v[3] + v[4], total = 0;
            for (auto x : v) total += x;
            uint64_t busy = total - idle;
            std::lock_guard<std::mutex> lock(m_);
            if (cpuPrevTotal_ && total > cpuPrevTotal_) {
                o << "cpu_load_pct " << (100 * (busy - cpuPrevBusy_) / (total - cpuPrevTotal_))
                  << "\n";
            }
            cpuPrevBusy_ = busy;
            cpuPrevTotal_ = total;
        }
    }
    if (DIR* d = opendir(realPath("/sys/devices/system/cpu/cpufreq").c_str())) {
        std::vector<std::string> pols;
        while (auto* e = readdir(d))
            if (startsWith(e->d_name, "policy")) pols.push_back(e->d_name);
        closedir(d);
        std::sort(pols.begin(), pols.end());
        for (auto& p : pols) {
            std::string base = "/sys/devices/system/cpu/cpufreq/" + p + "/";
            std::string cur, mn, mx;
            if (readLine(base + "scaling_cur_freq", &cur)) o << "cpu_" << p << "_cur " << cur << "\n";
            if (readLine(base + "scaling_min_freq", &mn)) o << "cpu_" << p << "_min " << mn << "\n";
            if (readLine(base + "scaling_max_freq", &mx)) o << "cpu_" << p << "_max " << mx << "\n";
        }
    }
    for (auto& s : cfg_.stats) {
        std::string path = s.path, v;
        if (startsWith(path, "zone:")) {
            path = zonePath(path.substr(5));
            if (path.empty()) continue;
        }
        if (!readLine(path, &v)) continue;
        // The first number on the line: "95 %", "fps: 59.9 duration:..."
        size_t i = v.find_first_of("-0123456789");
        if (i == std::string::npos) continue;
        char* end = nullptr;
        double n = strtod(v.c_str() + i, &end);
        if (s.div != 1) {
            v = std::to_string((long long)n / s.div);
        } else {
            v = v.substr(i, end - (v.c_str() + i));
        }
        o << s.name << " " << v << "\n";
    }
    o << "data_free " << freeBytes("/data") << "\n";
    return o.str();
}

}  // namespace strand
