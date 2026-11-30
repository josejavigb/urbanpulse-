---
estado: implementada
modulo: frontend
rf: [RF02, RF14]
autor: fernan92005
fecha: 2026-11-28
---

# 012 · Navegación superior y temas

Issue [#254](https://github.com/josejavigb/urbanpulse-/issues/254). El diseño y la coordinación de entregas se recogen en [#201](https://github.com/josejavigb/urbanpulse-/issues/201). La guía de vistas aprobadas se mantiene en la [PR #232](https://github.com/josejavigb/urbanpulse-/pull/232).

Fernando aprobó la spec el 28 de noviembre de 2026, incluida la marca de la PR #232.

[Plan y resultados de verificación](plan.md) · [Acceso móvil](screenshots/acceso-movil-oscuro.png) · [Bandeja móvil](screenshots/bandeja-movil-claro.png) · [Administración en escritorio](screenshots/administracion-escritorio-oscuro.png)

## Objetivo y alcance

Dar a los cuatro perfiles actuales una cabecera común y accesible en móvil y escritorio. La navegación principal pasa a la parte superior. El logo queda a la izquierda y el selector de tema y el acceso a la cuenta quedan a la derecha. Las pantallas conservan su contenido, funciones y permisos. La cabecera de acceso y registro comparte el tema y la marca. La portada y la escena 3D corresponden a #202 y #203. La gestión de sesión caducada y el futuro rol de auditor corresponden a #207.

## Criterios de aceptación

1. **Dado** un ciudadano, operador, técnico o administrador autenticado, **cuando** usa la cabecera, **entonces** puede acceder a los destinos que ofrece hoy la navegación de su perfil. La ruta activa tiene indicación visual y `aria-current`. El mapa pendiente aparece como «En preparación». El acceso directo y su autorización siguen las guardas actuales. El perfil es accesible desde la cuenta.
2. **Dada** una pantalla con sesión a 320, 360, 390, 768 o 1366 px, **cuando** cambia la anchura o se aumenta el zoom, **entonces** el logo sigue a la izquierda y los controles de cuenta a la derecha. Los destinos que se plieguen permanecen accesibles desde la cabecera, sin desbordamiento horizontal. El contenido tiene un único `main` y un formulario abierto conserva sus datos al redimensionar.
3. **Dado** un usuario de teclado, **cuando** recorre la página, **entonces** puede saltar al contenido, usar tema y cuenta y abrir la navegación plegada. Si hay un desplegable abierto, `Escape` lo cierra y devuelve el foco a su control. El foco visible, los límites de controles y el texto tienen contraste de nivel AA en ambos temas. Los controles táctiles de la cabecera tienen al menos 48 px.
4. **Dado** un navegador sin elección guardada, **cuando** abre una ruta con sesión o de acceso o cambia el tema del sistema, **entonces** se aplican el tema y el `theme-color` correspondientes. La primera aplicación ocurre antes de pintar. **Dado** que el usuario acciona el botón con puntero o teclado, **cuando** cambia el tema del sistema, navega o recarga, **entonces** se mantiene el tema elegido y el lector de pantalla puede identificar el control y su estado. Si el almacenamiento falla, la elección se mantiene durante la sesión de la aplicación. El listener se retira al desmontar la aplicación. Las transiciones respetan `prefers-reduced-motion`.
5. **Dada** una cuenta con avisos sin leer, **cuando** consulta la campana o marca un aviso como leído, **entonces** la cabecera refleja el total del servicio según la [spec frontend/010](../010-numero-de-avisos-en-la-campana/spec.md). A partir de 100 se muestra `99+` y el nombre accesible incluye el valor exacto. Un error conserva el último total de esa cuenta y un cambio de cuenta nunca muestra el total anterior.

## Contrato, eventos y datos

Se mantienen la API y los errores vigentes de identidad y avisos, incluido `GET /api/v1/notifications/unread-count` del usuario autenticado. Las rutas, permisos y destinos de inicio siguen en `app/access.ts`, `app/guards.tsx` y `app/routes.tsx`. Se conserva un solo `UnreadCountProvider`. No hay endpoints, eventos ni migraciones nuevos. La única persistencia nueva es la preferencia visual `light` o `dark` en `localStorage`, independiente de la identidad y del token.

## Impacto y revisión

- **P1 · Nacho** revisa acceso a cuenta, guardas y compatibilidad con #207. `AuthLayout` conserva los formularios de login y registro.
- **P3 · José** revisa el consumidor del contador. Se conserva su fuente y ciclo de actualización integrados en #251.
- **P2, P4 y P5** son consumidores de la estructura compartida. Se verifican entrada al alta, vuelta al detalle y navegación a bandeja, junto al estado actual de Mapa. La PR #253 modifica la bandeja y conserva su entrega separada.

## Supuestos y decisiones para revisión

- `[CONFIRMADO]` Los cuatro perfiles, permisos vigentes y total de avisos se conservan. La base del cambio es `6c6c9ca`.
- `[CONFIRMADO]` Se usará la marca de la PR #232 en la cabecera.
- `[INFERIDO]` Se parte del tema del sistema y se utiliza la elección local desde la primera carga después de guardarla. La navegación cabe en una fila en escritorio y usa un desplegable de cabecera en móvil cuando lo necesite.
