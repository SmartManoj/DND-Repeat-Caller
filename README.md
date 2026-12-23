# DND Repeat Caller

An Android app that lets a repeat caller ring during Do Not Disturb when the default phone app
breaks this function.

## The problem

Do Not Disturb has the option "Allow repeat callers": if the same number calls again in
15 minutes, the phone rings. Android learns about a caller from the call notification of the
default phone app. Some phone apps post that notification without the caller's number (seen with
Truecaller as the default phone app). Android then never sees a repeat caller, and the second
call is silent too.

## What the app does

- For each incoming call, the app posts a silent call notification with the caller's number and
  removes it at once. Android records the caller, and its own repeat caller rule works again.
- If Android does not ring for a repeat caller, the app rings on the alarm volume (backup alarm).
- For a call that Do Not Disturb lets ring, the app shows its own call alert with Answer and
  Decline, because Do Not Disturb hides the phone app's alert.

All data stays on the phone. The app has no internet permission.

## Two variants

| Variant | Source of the caller's number | Use |
| --- | --- | --- |
| `full` | The call-state broadcast. This needs the Call logs permission. | Installation by hand |
| `play` | The call screening role ("Caller ID & spam app"). No Call logs permission. | Google Play |

Google Play does not allow the Call logs permission for this type of app, so the `play` variant
uses the call screening role. Android uses only one call screening app. Thus the `play` variant
takes that role from the app that had it.

## Setup on the phone

1. Open the app and allow the permissions. In the `play` variant, also set the app as the
   "Caller ID & spam app".
2. In the Do Not Disturb mode that you use, set Calls to "None" or "Starred contacts", and turn
   on "Allow repeat callers".

## Build

You need JDK 17 or later and the Android SDK with platform 36.

```
./gradlew assembleFullRelease   # app/build/outputs/apk/full/release/app-full-release.apk
./gradlew bundlePlayRelease     # app/build/outputs/bundle/playRelease/app-play-release.aab
```

The `full` release uses the debug key. The `play` release uses the upload key from the
environment variables `KS` (keystore file), `KS_ALIAS` and `KS_PASS`. Without them, it uses the
debug key.

## Test tool

`testcaller` is a second app, for tests only. It makes fake incoming calls through Android's
Telecom service, so that a test needs no second phone. adb sends its commands:

```
T="am broadcast --include-stopped-packages -n com.smartmanoj.dnd.testcaller/.Cmd -a com.smartmanoj.dnd.testcaller.CMD"
adb shell $T --es cmd register
adb shell telecom set-phone-account-enabled com.smartmanoj.dnd.testcaller/.FakeConnectionService dnd-test-line 0
adb shell $T --es cmd call --es number +12025550143 --ei secs 8
```

Other commands: `zen_on` and `zen_off` (a temporary Do Not Disturb mode), `ringtone_silent` and
`ringtone_restore` (tests without sound), `unregister`.
