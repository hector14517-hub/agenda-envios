# Agenda Envíos

App Android que manda por WhatsApp los recordatorios de las citas de **Agenda de Consulta** y anota sola quién confirmó (SÍ) o pidió cambio (NO).

- 📘 **¿Vas a instalarla?** Sigue la [Guía de instalación](GUIA_INSTALACION.md).
- 🧪 Lista de revisión para la [prueba piloto](PRUEBA_PILOTO.md).
- 📝 [Ideas pendientes](IDEAS_PENDIENTES.md) para las siguientes versiones.
- ✅ [Cómo aprobar los cambios y estrenar la nueva versión](COMO_APROBAR_CAMBIOS.md) (para el dueño del proyecto).
- ⬇️ La versión más reciente está en [Releases](../../releases/latest) (archivo `AgendaEnvios.apk`).

## Para quien mantiene el proyecto

- El código está en `app/`. Cada cambio se propone en una rama y un *pull request* hacia `main`.
- `.github/workflows/revisar.yml` comprueba que compile en cada *pull request* (no publica nada).
- `.github/workflows/build.yml` compila, firma y publica el APK **cada vez que cambia `main`**.
  Necesita los secretos `KS_B64` (llave de firma) y `KS_PASS` (su contraseña).
