<script lang="ts">
  import { APK_URL, inApp } from '../lib/androidApp'
</script>

<div class="screen scroll">
  <header class="bar">
    <a href="#/" class="back" aria-label="Volver">←</a>
    <strong>App para Android</strong>
  </header>
  <main class="content">
    {#if inApp()}
      <p class="ok">Ya estás usando la app.</p>
    {/if}
    <h2>¿Por qué una app?</h2>
    <p>
      Las fotos esféricas guardan dónde se hicieron, y CragShade usa esa ubicación para poner la foto en el mapa y
      calcular el sol. Pero desde Android 10, por privacidad, <strong>el sistema borra la ubicación de las fotos que se
      entregan a un navegador</strong>: la web recibe la foto sin GPS y te toca marcar el punto a mano (o usar dónde
      estás ahora, que no sirve si subes la foto desde casa).
    </p>
    <p>
      Una app puede pedir permiso para ver la ubicación de tus fotos y leer el original. Esta app es la misma web de
      CragShade, con su propia galería que sí lee la ubicación. No guarda ni envía nada más: la foto solo se sube cuando
      la publicas, igual que en la web.
    </p>
    <h2>Cuándo usarla</h2>
    <ul>
      <li>Si subes fotos desde un móvil Android y no estás en la pared (en iPhone y en el ordenador la web ya la lee).</li>
      <li>Si al subir una foto la web te dice que no trae ubicación.</li>
    </ul>
    <h2>Cómo instalarla</h2>
    <ol>
      <li>Descarga el APK y ábrelo. Android te pedirá permitir instalar apps de esta fuente (el navegador o Archivos).</li>
      <li>Al elegir la primera foto, da permiso para ver las fotos y <strong>su ubicación</strong>.</li>
      <li>Elige la foto en la app, o compártela desde la galería con «Subir a CragShade».</li>
    </ol>
    <p><a class="primary button" href={APK_URL} download>Descargar la app (APK)</a></p>
    <p class="muted">No está en Google Play: es una app pequeña (menos de 100 KB) que se instala a mano. Android 10 o superior.</p>
  </main>
</div>

<style>
  .content {
    padding: 0 1rem calc(2rem + env(safe-area-inset-bottom));
    max-width: 40rem;
  }
  h2 {
    font-size: 1.05rem;
    margin: 1.2rem 0 0.4rem;
  }
  .back {
    font-size: 1.2rem;
    text-decoration: none;
    padding: 0 0.5rem;
  }
  .button {
    display: inline-block;
    text-decoration: none;
  }
</style>
