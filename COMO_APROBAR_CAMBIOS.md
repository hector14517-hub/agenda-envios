# Cómo aprobar los cambios y estrenar la nueva versión

Guía para el dueño del proyecto. Cada noche se proponen mejoras en una **propuesta de cambios** (en GitHub se llama *pull request*). Nada llega a la app de los psicólogos hasta que tú la apruebas.

## 1. Revisar la propuesta

1. Entra a github.com/hector14517-hub/agenda-envios y toca la pestaña **Pull requests**.
2. Abre la propuesta más reciente (se llama «Noche AAAA-MM-DD: …»).
3. Lee el resumen de arriba: dice qué cambia y si necesitas hacer algo antes (por ejemplo, crear un secreto).
4. Baja hasta el final. Debe decir **«All checks have passed»** con una palomita verde ✅. Eso significa que la app compila y que las pruebas automáticas pasaron.
   - Si dice que algo falló ❌, **no la apruebes**. La siguiente noche se corrige.

## 2. Aprobarla

1. Toca el botón verde **Merge pull request** → **Confirm merge**.
2. GitHub empieza a fabricar la nueva versión de la app (tarda unos 3 minutos).
   Puedes verlo en la pestaña **Actions**: cuando «Compilar app» tenga palomita verde, ya está lista.

## 3. Instalar la nueva versión en tu teléfono

1. En el teléfono abre github.com/hector14517-hub/agenda-envios/releases/latest
2. Toca **AgendaEnvios.apk** para descargarlo y ábrelo.
3. Toca **Actualizar**. Tus ajustes y permisos se conservan.
4. Abre la app y revisa que el número de versión (abajo de todo) sea el nuevo.

## Si algo sale mal

- **La compilación falló después de aprobar:** la versión anterior sigue funcionando; nadie recibe una app rota. Avisa en la siguiente propuesta o deja que la siguiente noche lo revise.
- **Quieres deshacer una propuesta ya aprobada:** abre la propuesta y toca **Revert**. Eso crea otra propuesta que deshace los cambios, y la apruebas igual que las demás.
