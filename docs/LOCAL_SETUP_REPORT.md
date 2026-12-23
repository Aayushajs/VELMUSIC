# Local setup report

Setup on 23 December 2026, on Windows 11. The first half covers the original app at commit `3a5f2b9`. Sanayu's own changes are on the `sanayu` branch.

## Environment

| Item | Found | Action |
| :-- | :-- | :-- |
| Repository | `D:\Shiny`, full history (447 commits) | None |
| JDK | 17 only; the build needs 21 | Gradle downloaded JDK 21 itself, to `%USERPROFILE%\.gradle\jdks` |
| Android SDK | `D:\Android\sdk`, platform 36, NDK 27.0.12077973 | `local.properties` created (ignored by git) |
| Android Studio | Not in its default folder | Not needed |
| Node | 22.21.1 | `npm ci` in `server/` |
| Emulator | One AVD, `velchat`, from another project | Left alone. New AVD `shiny_test` created in `D:\android-avd` |

## Results for the original app

| Check | Result |
| :-- | :-- |
| Android build, `X86_64FossDebug` | Passed on the second try. The first failed on a temporary DNS error for `dl.google.com` |
| App opens | Passed |
| Search | Passed. The first attempt failed while the emulator was overloaded; Retry worked. "tum hi ho" returned the expected song first |
| Playback | Passed for one song, watched to 1 min 13 s with 2 min 30 s loaded. The first start took about 40 seconds on the overloaded emulator |
| Social Worker, port 8787 | Passed, 17 of 17 API checks |
| Room Worker, port 8788 | Passed, 35 of 35 WebSocket checks |

YouTube refused some stream requests (HTTP 403) before a fallback worked. This is the fragility described in [MUSIC_PROVIDER_ANALYSIS.md](MUSIC_PROVIDER_ANALYSIS.md).

## Not verified

| Item | What is missing |
| :-- | :-- |
| Synchronised audio on two phones | A second device |
| Google sign-in, Crashlytics, Analytics | A Firebase project and `google-services.json` |
| Release build | A signing key |
| Last.fm | API key and secret |

## Run it again

Commands are for Git Bash. In PowerShell use `.\gradlew.bat`.

Room and partner server, needed by the emulator:

```bash
cd /d/Shiny/server
npm ci
npm run together:dev
```

Social server, optional:

```bash
cd /d/Shiny/server
cp .dev.vars.example .dev.vars
npm run db:local
npm run dev
```

Server tests:

```bash
npm run together:test         # two-person rooms, needs together:dev
npm run together:test:pair    # partner notifications, starts its own server
npm run together:dev:group    # then, in another terminal:
npm run together:test:group   # the original group listening
```

App. This machine has 16 GB of RAM, so these flags replace the project's 6 GB and 8 GB limits:

```bash
cd /d/Shiny
./gradlew :app:assembleX86_64GmsDebug "-Dorg.gradle.jvmargs=-Xmx4g -XX:MaxMetaspaceSize=1g -Dfile.encoding=UTF-8" -Pkotlin.compiler.execution.strategy=in-process --max-workers=4
```

Close the emulator while building. Then:

```bash
emulator -avd shiny_test
adb install -r app/build/outputs/apk/x86_64Gms/debug/app-x86_64-gms-debug.apk
adb shell am start -n com.sanayu.app.debug/com.shiny.music.MainActivity
```

For a real phone, build `:app:assembleArm64GmsDebug`.

## If something fails

| Problem | Fix |
| :-- | :-- |
| `No such host is known` during a build | Network or DNS. Try again |
| Emulator very slow | Close the Gradle daemon (`./gradlew --stop`) and other heavy apps |
| Emulator never finishes booting | `emulator -avd shiny_test -wipe-data` resets the test device |
| Listen Together says the server didn't answer | `npm run together:dev` isn't running |
