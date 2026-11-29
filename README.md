<p align="center">
  <img src="docs/assets/aionsonda-banner.svg" alt="AionSonda: Android Auto en la pantalla de tu GAC AION" width="100%" />
</p>

<p align="center">
  <strong>Tu coche no trae Android Auto. Tu teléfono sí.</strong><br />
  AionSonda los une: conecta el celular al receptor de fábrica <em>ICCOA CarLink</em> de los GAC AION<br />
  y muestra Android Auto en la pantalla del coche, con sonido, táctil y la pantalla del teléfono apagada.
</p>

<p align="center">
  <img alt="Licencia AGPL-3.0" src="https://img.shields.io/badge/licencia-AGPL--3.0-22c55e?style=for-the-badge" />
  <img alt="Android 10 o posterior" src="https://img.shields.io/badge/Android-10%2B-3ddc84?style=for-the-badge&logo=android&logoColor=white" />
  <img alt="Kotlin" src="https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7f52ff?style=for-the-badge&logo=kotlin&logoColor=white" />
  <img alt="Estado alpha" src="https://img.shields.io/badge/estado-alpha-f59e0b?style=for-the-badge" />
</p>

<p align="center">
  <a href="#-míralo-funcionando">Video</a> ·
  <a href="#-qué-se-busca">Qué se busca</a> ·
  <a href="#-qué-se-ha-logrado">Qué se ha logrado</a> ·
  <a href="#-cómo-funciona">Cómo funciona</a> ·
  <a href="#-instalación">Instalación</a> ·
  <a href="#-primer-uso">Primer uso</a> ·
  <a href="#-preguntas-frecuentes">Preguntas</a> ·
  <a href="#-créditos-y-licencia">Créditos</a>
</p>

---

## 🎬 Míralo funcionando

<p align="center">
  <a href="https://youtu.be/T-HhDr9PS3w" title="Ver el video en YouTube">
    <img src="https://img.youtube.com/vi/T-HhDr9PS3w/hqdefault.jpg" alt="Video: cómo nace AionSonda, cómo se configura y cómo funciona" width="720" />
  </a>
  <br />
  <sub>▶️ <a href="https://youtu.be/T-HhDr9PS3w"><strong>Ver en YouTube</strong></a>: cómo nació el proyecto, cómo se configura y cómo funciona en el coche.</sub>
</p>

## 🎯 Qué se busca

Muchos coches chinos, como los **GAC AION**, no traen Android Auto ni Apple CarPlay. Solo traen
**ICCOA CarLink**, un sistema de proyección pensado para unos pocos teléfonos y apps chinas. Si tu
teléfono es internacional, la pantalla del coche se queda sin mapas, sin tu música y sin tus mensajes.

El coche **no permite instalar apps**, así que la solución tiene que vivir entera en el teléfono.

**AionSonda** es esa solución, abierta y gratuita:

- 📱 **Una sola app en el teléfono.** No se toca, flashea ni modifica nada del coche.
- 🗺️ **Android Auto real en la pantalla del coche**: Maps o Waze, Spotify, YouTube Music, WhatsApp,
  el asistente de Google…
- 🔊 **El sonido sale por los altavoces del coche**, no por el teléfono.
- 👆 **Táctil** desde la pantalla del coche.
- 🌙 **Pantalla del teléfono apagada** mientras proyecta: el celular puede ir guardado y bloqueado.
- 🔓 **Código abierto**: cualquiera puede revisarlo, mejorarlo y adaptarlo a otros modelos.

## 🏁 Qué se ha logrado

| | Estado |
|---|---|
| Conexión con el receptor ICCOA CarLink por Bluetooth LE y Wi-Fi Direct | ✅ Funciona en GAC AION i60 |
| Autenticación con el código de 6 dígitos del coche | ✅ Funciona en GAC AION i60 |
| Vídeo de Android Auto en la pantalla del coche (1920×960, 30 fps) | ✅ Funciona en GAC AION i60 |
| Sonido de Android Auto por los altavoces del coche | ✅ Funciona; verificado en el teléfono |
| Táctil desde la pantalla del coche | ✅ Funciona en GAC AION i60 |
| Pantalla del teléfono apagada y bloqueada durante la proyección | ✅ Funciona |
| La música sigue sonando al conectar (sin pausas) | ✅ Corregido; verificación en el coche pendiente |
| Botones del volante (siguiente, anterior, voz, llamar…) | 🧪 Implementado; verificación en el coche pendiente |
| Cierre automático de Android Auto al bajarse del coche | 🧪 Implementado; verificación en el coche pendiente |
| GAC AION UT | 🔧 En progreso: conecta por Bluetooth, falta el emparejamiento |
| Otros modelos con ICCOA CarLink | ❓ Sin probar; tus diagnósticos ayudan |

> Proyecto **experimental** hecho por y para propietarios. Úsalo con el coche **estacionado** mientras
> lo configuras y conduce siempre con atención a la vía.

## ✨ Lo que hace por ti

### Una pantalla que te dice qué falta
AionSonda revisa el teléfono antes de conectar y te lleva directo a cada ajuste: Bluetooth, Wi-Fi,
permisos, acceso a notificaciones, Android Auto, batería… Todo tiene **su botón**. Si instalaste
la app desde un APK y Android bloquea un permiso como «ajuste restringido», una guía de tres pasos
te explica dónde está la opción en Samsung, Xiaomi/Redmi o Pixel.

### Primeros pasos con Android Auto, guiados
Si Android Auto nunca se usó en ese teléfono, el coche se conecta pero se queda sin imagen: Android
Auto está esperando que aceptes sus pantallas en el celular. El asistente **«Primeros pasos con
Android Auto»** te lleva paso a paso y termina con una **prueba real en el teléfono**, para que todo
quede aceptado antes de subir al coche.

### Detecta si el servidor de Android Auto está apagado
Android Auto apaga su «servidor de unidad principal» al reiniciar el teléfono o al actualizarse. Sin
él no hay imagen. AionSonda lo **detecta leyendo la notificación de Android Auto**, sin tocarlo, y
antes de buscar el coche te dice **«Enciende el servidor de Android Auto»** con un botón directo.

### Diseño moderno
Material You: toma los colores de tu fondo de pantalla, con modo claro y oscuro y letra grande sin
que nada se corte.

## 🧠 Cómo funciona

```mermaid
flowchart LR
    subgraph Phone["📱 Teléfono · AionSonda"]
        AA["Android Auto<br/>(app de Google)"]
        RX["Receptor Android Auto<br/>(Open Headunit Lite)"]
        AL["AionLink<br/>(conexión ICCOA)"]
        AA -- "protocolo Android Auto<br/>127.0.0.1:5277" --> RX
        RX -- "vídeo · audio PCM<br/>(dentro de la app)" --> AL
        AL -- "toques · botones<br/>del volante" --> RX
    end
    subgraph Car["🚗 GAC AION · receptor de fábrica ICCOA CarLink"]
        SCREEN["Pantalla"]
        SPK["Altavoces"]
    end
    AL -- "Bluetooth LE<br/>(código de 6 dígitos)" --> Car
    AL == "Wi-Fi Direct · RTSP<br/>vídeo H.264 + audio AAC" ==> SCREEN
    AL == "audio AAC" ==> SPK
    SCREEN -. "toques (UIBC)<br/>botones (CONTROL)" .-> AL
```

1. **El teléfono encuentra el coche** por Bluetooth LE y se presenta con el código de 6 dígitos que
   muestra la pantalla del coche.
2. **Crean una red Wi-Fi Direct** solo entre los dos y se autentican como lo haría el cliente oficial
   de CarLink.
3. **Android Auto arranca dentro del teléfono** y dibuja su interfaz en una superficie invisible, no
   en la pantalla del celular.
4. **AionLink codifica esa imagen** (H.264) y el sonido (AAC) y los envía a la pantalla y a los
   altavoces del coche.
5. **Los toques y los botones del volante** vuelven del coche al teléfono y llegan a Android Auto como
   si fuera una radio con Android Auto de fábrica.

Todo ocurre **dentro de una sola app**. El puente entre la parte que recibe Android Auto y la que
habla con el coche es interno, así que no hay segundas apps ni firmas compartidas.

## 📦 Instalación

**Necesitas:**
- Un teléfono Android 10 o posterior (funciona en Galaxy S25 Ultra; en pruebas en Redmi).
- La app **Android Auto** de Google Play, actualizada.
- Un GAC AION con **ICCOA CarLink** (probado en AION i60).

**Pasos:**
1. Consigue el APK de AionSonda (en [Releases](../../releases) cuando haya una versión publicada, o
   compílalo como se indica más abajo) y ábrelo para instalarlo. Si Android lo pide, permite
   instalar apps de esa fuente.
2. Abre **AionSonda**. La lista **«Antes de conectar»** te dirá qué activar, con un botón para cada cosa.

> Se instala junto a otras versiones (AionLink Sonda, OpenHeadunit Lite) sin reemplazarlas.

## 🚗 Primer uso

> 🎬 ¿Prefieres verlo? En el [video del proyecto](https://youtu.be/T-HhDr9PS3w) se muestra la configuración completa paso a paso.

1. Sigue el asistente **«Primeros pasos con Android Auto»** con el teléfono en la mano:
   1. Instala o actualiza Android Auto.
   2. Ábrelo una vez y acepta sus pantallas.
   3. Activa su modo desarrollador tocando 10 veces «Versión» en sus ajustes.
   4. Menú ⋮ → **«Iniciar servidor unidad princ.»**.
   5. Pulsa **«Probar ahora»** y acepta lo que pida en el teléfono.
2. Con el coche **estacionado**, abre **CarLink** en la pantalla del coche.
3. En AionSonda pulsa **«Buscar mi coche»** → **«Conectar»** y escribe el código de 6 dígitos que
   muestra el coche.
4. Listo: Android Auto aparece en la pantalla del coche. Puedes apagar la pantalla del teléfono.

## ❓ Preguntas frecuentes

<details>
<summary><strong>El coche se conecta pero la pantalla se queda negra y se desconecta a los 10 segundos</strong></summary>

Casi siempre es el **servidor de unidad principal de Android Auto**, que se apaga al reiniciar el
teléfono o al actualizar Android Auto. AionSonda te avisa si tiene acceso a notificaciones. Para
encenderlo: Android Auto → menú ⋮ → «Iniciar servidor unidad princ.». Si ya estaba encendido,
detenlo y vuelve a iniciarlo.
</details>

<details>
<summary><strong>¿La app puede encender sola el servidor de Android Auto?</strong></summary>

No. Android Auto lo declara como un servicio privado y ninguna otra app puede arrancarlo. Lo práctico
es dejarlo siempre encendido: no gasta batería, solo espera conexiones. AionSonda te avisa cuando se
apague.
</details>

<details>
<summary><strong>No puedo activar el táctil o el acceso a notificaciones («ajuste restringido»)</strong></summary>

Android 13 o posterior bloquea esos permisos en apps instaladas desde un APK. Pulsa «Activar» en
AionSonda y sigue la guía de tres pasos: intenta activarlo, ve a la información de la app → menú ⋮ →
«Permitir ajustes restringidos» y vuelve a activarlo.
</details>

<details>
<summary><strong>¿Se instala algo en el coche?</strong></summary>

No. El receptor ICCOA CarLink del coche se queda tal cual viene de fábrica; todo el trabajo lo hace
el teléfono. No hay flasheo, ni root, ni escritura en el bus CAN.
</details>

<details>
<summary><strong>Mi coche es otro modelo o no conecta</strong></summary>

En AionSonda, ve a «Opciones avanzadas y diagnóstico» → **«Exportar diagnóstico anonimizado»** justo
después de intentar conectar, **sin cerrar la app**, y compártelo en un *issue*. El diagnóstico no
incluye nombres, direcciones MAC, contraseñas ni el código del coche.
</details>

## 🗂️ Estructura del proyecto

| Ruta | Qué contiene | Licencia |
|---|---|---|
| [`aionlink/`](aionlink) | AionLink: Bluetooth LE, Wi-Fi Direct, sesión ICCOA, RTSP, vídeo, audio, táctil y teclas | GPL-3.0-or-later |
| [`app/`](app) | Receptor Android Auto (Open Headunit). La app única es la variante **`sonda`** | AGPL-3.0 |
| [`app/src/sonda/`](app/src/sonda) | Manifest, icono y comprobaciones propias de AionSonda | AGPL-3.0 |
| [`AIONSONDA.md`](AIONSONDA.md) | Notas técnicas: cómo se integran las dos partes y cómo compilar | — |

**Compilar (Windows):**

```powershell
$env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr'
./gradlew.bat :app:testSondaDebugUnitTest :app:assembleSondaDebug
```

El APK queda en `app/build/outputs/apk/sonda/debug/`.

## 🤝 Contribuir

Lo que más ayuda ahora:
- **Diagnósticos de otros modelos** con ICCOA CarLink: AION UT, AION Y, Hyptec, Trumpchi…
- Pruebas en más teléfonos: Xiaomi, Motorola, Pixel, OnePlus…
- Correcciones y mejoras en *pull requests* pequeños y bien explicados.

Este proyecto se basa en **análisis de interoperabilidad**: no incluye código ni bibliotecas
propietarias, credenciales privadas ni formas de saltarse la seguridad del coche.

## 🙏 Créditos y licencia

- **[Open Headunit](https://github.com/andreknieriem/open-headunit)** de André Knieriem, a su vez
  basado en **[headunit](https://github.com/mikereidis/headunit)** de Michael Reid: el receptor de
  Android Auto que AionSonda lleva dentro. Su README original está en
  [`docs/OPEN_HEADUNIT_README.md`](docs/OPEN_HEADUNIT_README.md).
- **[AionLink Open](https://github.com/codepdbh/aionlink-open)**: la conexión con el receptor ICCOA
  CarLink.

AionSonda se distribuye bajo la **[GNU AGPL-3.0](LICENSE)**. El código propio de AionLink conserva
su licencia **GPL-3.0-or-later** ([`aionlink/LICENSE`](aionlink/LICENSE)). Cada versión que se
distribuya debe ir acompañada de su código fuente completo.

<sub>Android Auto es una marca de Google LLC. GAC, AION y CarLink son marcas de sus respectivos dueños.
AionSonda es un proyecto independiente, sin relación con Google, GAC ni ICCOA.</sub>
