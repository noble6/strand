# Strand

Performance engine for Android: a native daemon, a system app, and a
faster SurfaceFlinger blur.

| Directory | What |
| --- | --- |
| `daemon/` | `strandd` (root, own SELinux domain) and `strandctl` |
| `apex/` | `org.strand.core`: the daemon and profiles as an updatable APEX |
| `app/` | Strand app: profiles, per-app profiles, gaming tools, system health, nerd mode, QS tiles |
| `config/` | generic profiles, `/system_ext/etc/strand/strand.conf` |
| `sepolicy/` | system_ext policy for strandd |
| `patches/` | patches for other repos (frameworks/native: Strand blur) |
| `bench/` | launch, jank and retention benchmark over adb |
| `tests/` | host tests for strandd against a fake sysfs |
| `tools/` | perfetto trace helpers |

## Using it in a ROM

Sync this repo to `vendor/strand`, then in the device:

    STRAND_DEVICE_CONFIG := $(LOCAL_PATH)/configs/strand/device.conf
    $(call inherit-product-if-exists, vendor/strand/strand.mk)

Apply `patches/frameworks/native/*` for the blur. Device policy grants
strandd any vendor sysfs it reads (see `sepolicy/device-vendor-example.te`).
Strand's public SELinux types go into the platform compat check through
`sepolicy/private/compat/202504/202504.ignore.cil`, which adds to the
`new_objects` attribute; the device needs a system_ext compat ignore file
that declares it (`(type new_objects) (typeattribute new_objects)`).

## strandd

Holds the profile and follows the foreground app for per-app profiles. Every
change it makes is journaled in `/data/misc/strand/journal` and undone when
the profile is left, when the daemon restarts after a crash, or (for
settings) after a reboot. The chosen profile and per-app list are kept in
`/data/misc/strand/state`.

### Working with Android, not around it

Strand switches Android's own controls (power HAL modes, battery saver) and
leaves alone what Android already manages, so nothing fights the system or
gets undone behind your back:

- Storage trim and f2fs GC are vold's idle maintenance. `[base]` turns on
  Smart Idle Maintenance (vold paces GC from the write rate and flash wear;
  built in since Android 13, off by default). The app can start vold's run
  now.
- App compilation is ART's background dexopt. The app can run ART's job now
  (`optimize`) instead of forcing its own compiler filters, which ART would
  replace on its next run anyway.
- App caches: PackageManager frees them when storage runs low. Clearing all
  of them stays a manual button.
- Memory is the kernel's and lmkd's: strandd only counts PSI pressure for
  the stats, unless a device adds `[pressure]` actions.
- Doze, Do Not Disturb and the refresh rate stay with the system and the
  user. Battery saver already caps the refresh rate at 60 Hz.

Other behaviour:

- Games: the app sends the installed games. One in front gets the gaming
  profile (auto game mode); so does any app that keeps the GPU above
  `gpu_busy_pct` for `gpu_busy_s`.
- Hot device (thermal status `hot_status` or worse): the `[hot]` actions
  apply (lighter blur) until it cools.
- Under `low_storage_pct` free space the app warns.

### Gaming tools

- Thermal scenes (`[scenes]`): the app sorts installed apps by kind (game,
  video, camera, navigation, browser, call, streaming) from Android's app
  category and the intents they handle; strandd writes the scene of the app
  in front to the vendor thermal daemon's switch (Xiaomi
  `thermal_message/sconfig`), as the stock ROM does. A profile can pin its
  own scene (`scene benchmark`).
- Game touch (`[touch]`): the Xiaomi touch feature device's game mode while a
  game is in front (or always, or never), an edge rejection level for it,
  and the display rotation so the controller knows which edges are which.
- Performance overlay: FPS, CPU, GPU, temperatures and memory over any app,
  from strandd's stats; in games, always, or from its quick settings tile.
- Game sessions: frame rate and temperatures for every game played a
  minute or more, with average and 1% low FPS; the last 20 are kept.

Left out on purpose: CPU and GPU limits (the power HAL owns them), kernel
tuning (init and vold set it) and charge limits (Lineage Health's charging
control owns the charger nodes).

### Config

`strand.conf` then `device.conf`; a later file adds lines to the same
sections. See `config/strand.conf` for every action.

    [profile performance]
    fixedperf on                      # power HAL FIXED_PERFORMANCE
    write /sys/devices/system/cpu/cpufreq/policy4/scaling_min_freq @pct:50

`@max`, `@min` and `@pct:N` pick a step from the frequency table next to the
node, so one config fits every bin of a chip. On devices whose power HAL owns
CPU and GPU limits (libperfmgr), use `fixedperf` and `powersave` and put the
limits in the HAL config instead: it restores its own values after boosts.

### Socket protocol

Init socket `/dev/socket/strandd`, one command per line. The reply is
`ok ...` or `err ...`, data lines, then a line with a single `.`.

| Command | |
| --- | --- |
| `ping`, `status`, `stats`, `profiles` | state and counters |
| `profile [NAME]` | get or set the profile |
| `app PKG PROFILE\|none`, `apps [clear]` | per-app profiles |
| `stop` | drop queued jobs |
| `games clear`, `games add PKG...`, `autogame on\|off` | game list and auto game mode |
| `thermal STATUS` | PowerManager thermal status (the app sends it) |
| `version` | daemon protocol version |
| `clearcache` | `pm trim-caches` for every app |
| `optimize` | ART's background dexopt job (`pm bg-dexopt-job`) |
| `scenes clear`, `scenes add SCENE PKG...` | app kinds for thermal scenes |
| `touch games\|all\|off`, `touch edge -1..3`, `rotation 0..3` | game touch |

    adb shell /apex/org.strand.core/bin/strandctl status

## Blur

`patches/frameworks/native/0001-renderengine-Add-the-Strand-blur-filter.patch`
adds `StrandBlurFilter`, the default algorithm after the patch
(`debug.renderengine.blur_algorithm=kawase2` goes back to stock).

It looks the same as stock Kawase dual filter (same shaders and radius
mapping) but skips work it has done before. SkiaRenderEngine tells it which
layers are below the blurred one; when they and the display settings match
an earlier frame, so do the input pixels:

- same rect and radius: the last result is reused, no GPU work
- same rect, new radius (shade or dialog fading in): the downsample pyramid
  is kept, only the upsample passes run

That is the notification shade over a still launcher or app, where only the
shade content moves. Front buffered and command stream layers turn the cache
off for the frame. Passes render to persistent 8-bit opaque surfaces (F16
only for HDR input) and discard old contents. `sys.strand.blur.lite=1` (set
by the battery profile) caps the passes at two; `ro.strand.blur.cache=false`
turns the cache off. Hit counts are logged every 1024 frames
(`logcat -s RenderEngine`) and passes show in perfetto as `StrandBlur *`.

## Updates without a ROM build

The daemon and the generic profiles ship as the updatable APEX
`org.strand.core` (product partition); the app is a normal priv-app.
`tools/make-release.sh`, run in the ROM tree that built the device's ROM,
publishes both with an `update.json` (versions, SHA-256) as a GitHub release.
The app's Updates screen checks the latest release, verifies the checksums,
and stages both in one install that applies on the next reboot (Android only
updates a persistent app that way, the same way Mainline modules update).
Package manager accepts them only with the same keys as the installed build.

Keys: run `vendor/strand/tools/make-keys.sh` once in a ROM tree. It creates
the APEX keys in `vendor/strand/apex/keys/`, which is never committed; the
build stops if they are missing. Back that folder up with your other signing
keys: updates must carry the same keys as the ROM.

## Licenses and credits

Strand is Apache-2.0. The Resona sound app is its own project now:
https://github.com/noble6/resona-android

- The blur builds on AOSP's KawaseBlurDualFilterV2 (The Android Open Source
  Project); Axion OS's blur research was read for ideas, no code is used.

## Tests

    tests/host-test.sh

Builds strandd for the host and checks profiles, stacking, crash recovery,
per-app switching, persistence, stats and maintenance commands against a
fake sysfs and a fake `cmd`.
