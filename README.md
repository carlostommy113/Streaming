# Streaming

Streaming es una aplicación de música para Android que reúne reproducción, búsqueda, biblioteca y herramientas para personalizar la escucha. Este repositorio contiene el código fuente y las compilaciones publicadas del proyecto.

> Este proyecto parte de Mochy Music, creado por [realidkroo](https://github.com/realidkroo/mochy-music). Streaming conserva la licencia GPL-3.0 y los avisos de atribución de los proyectos que utiliza.

## Qué incluye

- **Reproductor Android:** reproducción en segundo plano, cola de canciones, controles de reproducción y carátulas.
- **Letras:** búsqueda de letras sincronizadas, traducciones y vista de letras a pantalla completa cuando el proveedor las ofrece.
- **Biblioteca y descargas:** acceso a música local, gestión de descargas y contenido asociado disponible sin conexión.
- **Fondos visuales:** carátulas animadas, Canvas y videos seleccionados para acompañar la reproducción, según su disponibilidad.
- **Escucha en grupo:** salas compartidas para que varias personas participen en una cola.
- **Personalización:** opciones de apariencia y controles de audio.
- **Integraciones:** proveedores y módulos para servicios compatibles. El catálogo, la reproducción y algunas funciones dependen de cada proveedor, de sus cambios y de la conexión.

Streaming no aloja música. Las fuentes externas son independientes y pueden cambiar, requerir una cuenta o dejar de estar disponibles. Usa la aplicación respetando las condiciones de cada servicio y los derechos de sus creadores.

## Estructura del repositorio

| Ruta | Contenido |
|---|---|
| `app/` | Aplicación Android, interfaz, navegación y reproducción |
| `modules/` | API y módulos de integración con servicios |
| `providers/` | Integraciones auxiliares para datos y reconocimiento |
| `gradle/` | Versiones de herramientas y configuración de Gradle |
| `docs/` | Documentación adicional del proyecto |

La aplicación está escrita principalmente en Kotlin y usa Jetpack Compose para la interfaz. Gradle organiza el proyecto en módulos para separar la app de las integraciones.

## Descargar e instalar

Abre [Releases](https://github.com/carlostommy113/Streaming/releases) y descarga `app-universal-foss-release.apk`. La variante universal sirve para la mayoría de teléfonos y emuladores, pero ocupa más espacio que una variante compilada para una arquitectura específica.

Abre el APK descargado. Si Android lo solicita, permite temporalmente que el navegador o el gestor de archivos instale aplicaciones. Comprueba que el archivo provenga de las [Releases de este repositorio](https://github.com/carlostommy113/Streaming/releases).

## Compilar

1. Abre el repositorio en Android Studio y espera a que finalice la sincronización de Gradle.
2. Instala las versiones del Android SDK y JDK que solicita el proyecto.
3. Para compilar la variante universal de depuración en Windows:

   ```powershell
   .\gradlew.bat :app:assembleUniversalFossDebug
   ```

   En macOS o Linux, usa `./gradlew :app:assembleUniversalFossDebug`.

Las claves de firma y credenciales son locales y no deben añadirse al repositorio. Para crear una compilación release firmada, configura tu propio almacén de claves en el equipo.

## Licencia y créditos

- **Base de este fork:** Mochy Music, creado por [realidkroo](https://github.com/realidkroo/mochy-music).
- **Licencia:** GNU GPL-3.0 ([LICENSE](LICENSE)). Al redistribuir Streaming, conserva la licencia, los avisos de copyright y los créditos de los proyectos de los que deriva.

## Problemas y sugerencias

Abre un [issue](https://github.com/carlostommy113/Streaming/issues) e incluye el modelo del dispositivo, versión de Android, pasos para reproducir el problema y, si puedes, capturas o registros.

---
<!-- mochy-credit:start · f208ad37 -->
## Forking Mochy

Forks are welcome, that's what open source is for! Just two asks:

- **Keep the credit.** If you rename it, please keep credits of this app, the other project that helped mochy possible.
- **Keep it free.** Mochy is not monetized and never will be. Please don't put features behind a paywall. A donation page is fine.

<!-- mochy-credit:end -->

---

## These incredible project helped mochy a lot! check them out too :3

- **ViviMusic** by [vivizzz007Z](https://github.com/vivizzz007Z) )[Their repo](https://github.com/vivizzz007/vivi-music)) -- For the base app. This app is a fork from this project.
- **Metrolist** by [Mostafa Alagamy](https://github.com/mostafaalagamy) ([Repository](https://github.com/mostafaalagamy/Metrolist)) -- For the base framework.
- **SimpMusic** by [maxrave-dev](https://github.com/maxrave-dev) ([Repository](https://github.com/maxrave-dev/SimpMusic)) -- For the lyrics API provider.
- **Archivetune** by [Rukamori](https://github.com/rukamori) ([Repository](https://github.com/rukamori/ArchiveTune)) -- For design and architectural inspiration.
- **RiMusic / InnerTube** by [fast4x](https://github.com/fast4x) ([Repository](https://github.com/fast4x/RiMusic)) -- For YouTube Music InnerTube API service wrapper.
- **LRCLib** by [tranxuanthang](https://github.com/tranxuanthang) ([Repository](https://github.com/tranxuanthang/lrclib) / [Website](https://lrclib.net/)) -- For synchronized LRC lyrics provider integration.
- **Monochrome Music** by [monochrome-music](https://github.com/monochrome-music) ([Repository](https://github.com/monochrome-music/monochrome) / ([Website](https://monochrome.st)) -- Flac streams, visit their web, very cool one.
- **Auto Eq** ([Web](https://autoeq.app)) -- The equalizer database
- **lrc.red** ([Web](https://lrc.red)) -- Word-timed lyrics for millions of songs, free for everyone
- **InnertubeX** by [nyxiereal](https://github.com/nyxiereal) [Their repo](https://github.com/metrolistGroup/innertubex) For The Youtube stream extration lib

---

## Open source APIs mochy talks to!!

These are the open source apis and server we get gets its lyrics, streams and data from. They r free for everyone because of these good people, so go give them a star!

- **LyricsPlus** by [Ibra Al Tabian](https://github.com/ibratabian17) ([repos](https://github.com/ibratabian17/LyricsPlus)) s
- **Better Lyrics API** by [Boidushya](https://github.com/boidushya) ([repos](https://github.com/better-lyrics/api)) 
- **LRCLIB** by [tranxuanthang](https://github.com/tranxuanthang) ([repos](https://github.com/tranxuanthang/lrclib) / [Website](https://lrclib.net/)) 
- **SimpMusic Lyrics** by [maxrave-dev](https://github.com/maxrave-dev) ([repos](https://github.com/maxrave-dev/SimpMusic))
- **Unison Lyrics** ([repos](https://github.com/better-lyrics/unison))

---
