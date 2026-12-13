<script lang="ts">
  import { APK_URL } from './androidApp'

  interface Props {
    /** La foto ha llegado sin ubicación: aviso destacado. */
    missing?: boolean
  }
  let { missing = false }: Props = $props()
</script>

<div class="note" class:missing>
  {#if missing}
    <p>
      <strong>¿Tu foto sí tenía ubicación?</strong> Android se la quita a las fotos que se suben desde el navegador.
      Con la <strong>app de CragShade para Android</strong> se conserva y no tendrás que marcarla en el mapa.
    </p>
  {:else}
    <p>
      En Android el navegador no puede leer dónde se hizo la foto. Con la <strong>app para Android</strong> la ubicación
      se lee sola.
    </p>
  {/if}
  <p class="links">
    <a class="button" href={APK_URL} download>Descargar la app (APK)</a>
    <a href="#/app">¿Por qué una app?</a>
  </p>
</div>

<style>
  .note {
    border: 1px solid var(--line);
    border-radius: 10px;
    padding: 0.6rem 0.75rem;
    font-size: 0.9rem;
  }
  .note.missing {
    border-color: var(--accent);
  }
  .note p {
    margin: 0 0 0.5rem;
  }
  .links {
    display: flex;
    gap: 1rem;
    align-items: center;
    flex-wrap: wrap;
  }
  .links .button {
    text-decoration: none;
  }
</style>
