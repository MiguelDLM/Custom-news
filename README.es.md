# Strogoff

[![GitHub release (latest by date)](https://img.shields.io/github/v/release/MiguelDLM/strogoff?label=Última%20Versión)](https://github.com/MiguelDLM/strogoff/releases/latest)
[![GitHub top language](https://img.shields.io/github/languages/top/MiguelDLM/strogoff)](https://github.com/MiguelDLM/strogoff)
[![GitHub all releases](https://img.shields.io/github/downloads/MiguelDLM/strogoff/total?label=Descargas)](https://github.com/MiguelDLM/strogoff/releases)

[**Read in English**](README.md)

 Strogoff es un lector de noticias RSS/Atom moderno, ligero y centrado en la privacidad para Android. Desarrollado con Jetpack Compose, ofrece una experiencia de lectura fluida con soporte offline y control total sobre tus fuentes de noticias.

 Cambios incluidos en esta actualización:
 - Modo de lectura (por defecto) que muestra el artículo completo extraído del sitio cuando el feed solo proporciona un resumen.
 - El parseo del HTML se ejecuta después de los scripts personalizados que inyecte el usuario para que puedan modificar la página antes de la extracción (útil para saltar muros de pago o cargar contenido diferido).
 - Mejora en la búsqueda de scripts en GreasyFork: coincidencia más estricta por host, mejor manejo de subdominios y filtrado para evitar resultados genéricos no relacionados.
 - Mejoras de localización para 'Leyendo' y el banner de sugerencia de scripts.

## Características

*   **📰 Gestión Completa de Feeds**: Suscríbete a cualquier feed RSS o Atom. Organiza tus fuentes fácilmente por categorías.
*   **🔍 Búsqueda y Descubrimiento**: Funcionalidad de búsqueda integrada para encontrar feeds o artículos específicos. Incluye una lista curada de fuentes sugeridas.
*   **📡 Lectura Offline**: Los artículos se guardan localmente, permitiéndote leer el contenido completo incluso sin conexión a internet.
*   **🚫 Detección de Feeds Rotos**: Detecta y gestiona automáticamente las URLs de feeds inválidas o rotas para mantener tu biblioteca limpia.
*   **🎨 Personalización**: 
    *   Soporte para Modo Oscuro/Claro.
    *   Agrupa los feeds por País o Categoría.
*   **🔒 Privacidad**: Sin rastreo, sin anuncios. Tus datos permanecen en tu dispositivo.

## Capturas de Pantalla

*(Añade tus capturas aquí)*

## Instalación

Descarga el último APK desde la página de [Releases](https://github.com/MiguelDLM/strogoff/releases).

## Tecnologías Usadas

*   **Kotlin** - Lenguaje moderno para Android.
*   **Jetpack Compose** - Kit de herramientas moderno para interfaces nativas.
*   **Room Database** - Persistencia de datos local robusta.
*   **Coroutines & Flow** - Programación asíncrona.
*   **WorkManager** - Sincronización fiable en segundo plano.

## Licencia

Este proyecto es de código abierto.
