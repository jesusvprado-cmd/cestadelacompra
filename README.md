# Lista de la compra

App Android con una lista de la compra compartida entre dos móviles. Lo que añade uno aparece al momento en el otro.

- Varias listas (Compra, Gadis, Farmacia…).
- Ordenada por secciones del súper, en el orden de vuestros pasillos.
- Cantidad, quién lo añadió y cuándo. Al tachar, quién lo cogió.
- Habituales: lo que compráis a menudo, para añadirlo con un toque.
- «Puede que falte»: tras tres compras de un producto, sugiere cuándo toca reponerlo.
- Widget para la pantalla de inicio con lo que falta por coger.
- Foto de una lista, captura o receta (la lee Gemini) y dictado por voz.
- Compartir con la app un mensaje de WhatsApp o una imagen para añadir lo que dice.
- Funciona sin cobertura y envía los cambios cuando vuelve, aunque la app esté cerrada.
- Avisa de lo que añade el otro móvil con la app cerrada (Android lo mira cada 15 minutos o más).
- Se actualiza desde el propio móvil.

## Puesta en marcha (una sola vez)

### 1. Firebase

1. En **console.firebase.google.com**, crea un proyecto.
2. **Realtime Database → Crear base de datos**, en Bélgica (europe-west1), en modo bloqueado.
3. En **Reglas**, pega esto y publica:

   ```json
   {
     "rules": {
       ".read": false,
       ".write": false,
       "hogares": {
         "$casa": {
           ".read": "$casa.length >= 20",
           ".write": "$casa.length >= 20"
         }
       }
     }
   }
   ```

   Solo puede leer la lista quien tenga el código de 24 letras que genera la app.
4. Copia la dirección de la base de datos (`https://…firebasedatabase.app`).

El plan gratuito sobra para dos personas.

### 2. Gemini (para fotos y dictado)

En **aistudio.google.com → Get API key → Create API key**. Se pega en Ajustes → Avanzado. Sin clave la app funciona, pero no lee fotos. En el nivel gratuito Google puede usar lo que se envía (fotos de listas y frases dictadas).

### 3. Compilar e instalar

Cada cambio en `main` se compila solo con GitHub Actions, se firma y se publica en **Releases**. La primera vez, descarga `ListaCompra.apk` de Releases e instálalo en los dos móviles. Desde ahí, la app avisa de cada versión nueva.

La firma está en dos secretos del repositorio (**Settings → Secrets and variables → Actions**): `KEYSTORE_B64` (la clave en base64) y `KEYSTORE_PASS` (su contraseña). Guarda una copia aparte: sin ellos, las versiones nuevas no se instalan encima.

### 4. Conectar los dos móviles

- **Primer móvil:** tu nombre → «Crear nuestra lista» → pega la dirección de Firebase. Luego **Ajustes → Enviar el código** por WhatsApp.
- **Segundo móvil:** su nombre → «Tengo un código» → pega el mensaje → **Unirme**.

El código lleva la dirección de Firebase y la clave de Gemini. Si se filtra: **Ajustes → Avanzado → Cambiar a un código nuevo**, elige borrar la antigua y vuelve a enviarlo.

## Si algo falla

**Ajustes → Avanzado → Registro de pruebas → Copiar todo**. La clave de Gemini y el código de casa salen tapados.

- Error de permiso: las reglas de Firebase están mal pegadas o sin publicar.
- El micrófono no hace nada: hace falta la app de Google instalada y actualizada.

## Por dentro

```
hogares/<código>/
  listas/<id>        { nombre, orden, secciones }
  items/<lista>/<id> { nombre, cantidad, seccion, por, hecho, hechoPor, cuando, creado }
  habituales/<clave> { nombre, seccion, veces, ultima, compras: { dAAAAMMDD: lista }, hasta }
  ajustes/orden      "fruta,carne,…" (si la lista no tiene el suyo)
```

| Archivo | Qué hace |
|---|---|
| `app/src/main/assets/index.html` | pantalla y lógica (HTML + JavaScript) |
| `MainActivity.java` | puente con Android: red, directo, cámara, voz, compartir |
| `Actualizaciones.java` | busca versiones nuevas en segundo plano |
| `Sincronizar.java` | con la app cerrada, envía lo pendiente y avisa de novedades |
| `Widget.java` | widget de la pantalla de inicio |
| `Red.java` | peticiones a internet |
| `.github/workflows/build.yml` | compila, firma y publica el APK |

Se habla con Firebase por REST, con una conexión en directo mientras la app está abierta. Los cambios se aplican primero en el móvil y, sin red, quedan en cola. `index.html` se puede abrir en el navegador del ordenador para probar (botón «Probar sin conexión»).
