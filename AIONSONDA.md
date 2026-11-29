# AionSonda

AionSonda (`codepdbh.aionsonda.unit`) is a single Android app that connects a phone to the factory ICCOA
CarLink receiver of GAC AION cars and shows Android Auto on the car display. It combines two projects that
used to be installed as two apps:

| Part | Where | License |
|---|---|---|
| Android Auto receiver: Open Headunit (OpenHeadunit Lite edition) | `app/`, `contract/` | AGPL-3.0 (`LICENSE`, `COPYRIGHT_MICHAEL_REID_GPLv3AFFERO.txt`) |
| Car connection: AionLink (BLE, Wi-Fi Direct, ICCOA session, video/audio/touch to the car) | `aionlink/` | GPL-3.0-or-later (`aionlink/LICENSE`) |

The combined app is distributed under the **AGPL-3.0**, as section 13 of both licenses allows. AionLink's own
files keep their GPL-3.0-or-later notice. Every distributed build must come with its complete source code.

## How it fits together

- Flavor **`sonda`** of `:app` is the whole app. It reuses the Lite receiver (`src/lite`, fixed settings from
  `LiteDefaults`) and adds `:aionlink` as a dependency; AionLink's screen is the launcher.
- AionLink hands its video surface, an audio pipe, touches and steering-wheel keys to `AionLinkSurfaceService`
  exactly as before, but the service is now bound **inside this package** (not exported). No second app, no
  shared signing key.
- Self mode still connects to Android Auto's head unit server (`127.0.0.1:5277`): after a phone reboot or an
  Android Auto update, start it again in Android Auto → ⋮ → *Start head unit server*.

The other flavors (`github`, `playstore`, `lite`) are unchanged.

## Readiness and first use

- **"Antes de conectar"** lists what the phone needs, each with the button that fixes it: Bluetooth and nearby
  devices permission, Bluetooth and Wi-Fi switched on, location (Android 10–12), Android Auto installed, notification
  access, the receiver's safety notice and permissions, the head unit server, notifications and battery optimisation.
  The receiver's own checks are registered by `SondaReadinessProvider` (`app/src/sonda`).
- **"Primeros pasos con Android Auto"** guides a phone that never used Android Auto: install, open it once and accept
  its screens, enable developer mode, start the head unit server, and a local test that runs Android Auto on the phone
  so any consent screen is answered before driving off (without it the car gets no picture and disconnects).
- **Head unit server detection** reads Android Auto's own foreground notification ("Servidor de unidad principal en
  ejecución", channel `gearhead_connection_status`) through notification access. **Never probe `127.0.0.1:5277`**
  with a bare connect/close: measured on a Galaxy S25 with Android Auto 18.1, it leaves the server stuck; the next
  real session gets no version response and then fails with "Already connected".

## Build (Windows)

```powershell
$env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr'
./gradlew.bat :app:testSondaDebugUnitTest :app:assembleSondaDebug
adb install -r app\build\outputs\apk\sonda\debug\codepdbh.aionsonda.unit_1.0.0-alpha1_debug.apk
```

Note: the flavor is called `sonda` and not `unit` because AIDL writes its output path into a Java comment, and
a `\unitDebug` folder there is read by `javac` as an invalid `\u` Unicode escape on Windows.

## Status

Experimental. Built and unit-tested; not yet verified in a car.
