<script lang="ts">
  import { onDestroy, onMount } from 'svelte'
  import {
    CalibrationTracker,
    compassAccuracy,
    declination,
    requestCompassPermission,
    startCompass,
    startOrientation,
  } from '../lib/compass'
  import { cardinal } from '../lib/heading'
  import {
    coverFocal,
    edgePoint,
    offsetToCenter,
    project,
    rotateHeading,
    rotationMatrix,
    smooth,
    type Mat3,
    type View,
  } from '../lib/live'
  import SunControls from '../lib/SunControls.svelte'
  import { sunPath, sunPosition, visibleSegments } from '../lib/sun'
  import { dateToZoned, formatMinutes, tzFor, zonedToDate } from '../lib/time'

  // Modo live: la cámara con el sol y su trayectoria encima, para el día y la hora que se elijan.
  const FOV_KEY = 'cragshade.live.fov'
  const OFFSET_KEY = 'cragshade.live.offset'
  const NO_PERMISSION = 'Sin permiso para la brújula: el sol no se podrá colocar.'
  const NO_ORIENTATION =
    'Este navegador no da la orientación del móvil. Prueba con Chrome en Android, Safari en iPhone o la app de Android.'

  let video: HTMLVideoElement
  let canvas: HTMLCanvasElement
  let stream: MediaStream | null = null
  let stopOrientation: (() => void) | null = null
  let raf = 0

  let phase = $state<'start' | 'running'>('start')
  let error = $state('')
  let lat = $state<number | null>(null)
  let lon = $state<number | null>(null)
  let day = $state('')
  let minutes = $state(0)
  let showPanel = $state(true)
  let showSettings = $state(false)
  let fov = $state(load(FOV_KEY, 66))
  let offset = $state(load(OFFSET_KEY, 0))
  let gotOrientation = $state(false)
  // Calibración: «eight» = gesto del ocho para el sensor; «sun» = apuntar al sol de verdad y fijar el rumbo.
  let calib = $state<'none' | 'eight' | 'sun'>('none')
  let eightProgress = $state(0)
  let calibMsg = $state('')
  let accuracy = $state<number | null>(null)
  let stopEight: (() => void) | null = null
  let accTimer = 0

  let matrix: Mat3 | null = null

  const tz = $derived(lat != null && lon != null ? tzFor(lat, lon) : Intl.DateTimeFormat().resolvedOptions().timeZone)
  const decl = $derived(lat != null && lon != null ? declination(lat, lon) : 0)
  const sun = $derived(lat != null && lon != null && day ? sunPosition(zonedToDate(day, minutes, tz), lat, lon) : null)
  const path = $derived(lat != null && lon != null && day ? sunPath(day, tz, lat, lon, 10) : [])

  function load(key: string, fallback: number): number {
    try {
      const v = Number(localStorage.getItem(key))
      return localStorage.getItem(key) != null && Number.isFinite(v) ? v : fallback
    } catch {
      return fallback
    }
  }

  $effect(() => {
    try {
      localStorage.setItem(FOV_KEY, String(fov))
      localStorage.setItem(OFFSET_KEY, String(offset))
    } catch {
      /* sin almacenamiento */
    }
  })

  function setNow() {
    const z = dateToZoned(new Date(), tz)
    day = z.day
    minutes = Math.round(z.minutes / 10) * 10
  }

  onMount(() => {
    const z = dateToZoned(new Date(), tz)
    day = z.day
    minutes = Math.round(z.minutes / 10) * 10
  })

  async function begin() {
    error = ''
    // El permiso de la brújula en iOS tiene que pedirse dentro del gesto, antes de cualquier await largo.
    const compassOk = await requestCompassPermission()
    try {
      stream = await navigator.mediaDevices.getUserMedia({
        video: { facingMode: { ideal: 'environment' }, width: { ideal: 1920 }, height: { ideal: 1080 } },
        audio: false,
      })
    } catch (e) {
      error = 'No se pudo abrir la cámara: ' + (e as Error).message + '. Dale permiso de cámara y vuelve a intentarlo.'
      return
    }
    video.srcObject = stream
    await video.play().catch(() => {})
    phase = 'running'
    if (!compassOk) error = NO_PERMISSION
    stopOrientation = startOrientation((o) => {
      if (!gotOrientation && (error === NO_ORIENTATION || error === NO_PERMISSION)) error = ''
      gotOrientation = true
      matrix = smooth(matrix, rotationMatrix(o.alpha, o.beta, o.gamma))
    })
    setTimeout(() => {
      if (!gotOrientation) error = NO_ORIENTATION
    }, 2500)
    navigator.geolocation?.getCurrentPosition(
      (p) => {
        lat = p.coords.latitude
        lon = p.coords.longitude
        setNow()
      },
      () => (error = 'No se pudo saber dónde estás: activa la ubicación para calcular el sol.'),
      { enableHighAccuracy: true, timeout: 15000 },
    )
    accTimer = window.setInterval(() => (accuracy = compassAccuracy()), 1000)
    draw()
  }

  function startEight() {
    calibMsg = ''
    calib = 'eight'
    eightProgress = 0
    const tracker = new CalibrationTracker()
    stopEight?.()
    stopEight = startCompass(lat ?? 0, lon ?? 0, (r) => {
      tracker.add(r)
      eightProgress = tracker.progress
      if (tracker.done) {
        stopEight?.()
        stopEight = null
        calib = 'none'
        calibMsg = 'Brújula calibrada. Si el sol sigue sin cuadrar, usa «Con el sol».'
      }
    })
  }

  function startSun() {
    calibMsg = ''
    const now = sunNow()
    if (!now || now.altitude < 2) {
      calibMsg = 'Ahora el sol está bajo el horizonte: calibra con el sol cuando se vea.'
      return
    }
    setNow()
    calib = 'sun'
  }

  function sunNow() {
    return lat != null && lon != null ? sunPosition(new Date(), lat, lon) : null
  }

  function fixSun() {
    const now = sunNow()
    if (!matrix || !now) return
    offset = Math.round(offsetToCenter(rotateHeading(matrix, -decl), now.azimuth) * 2) / 2
    calib = 'none'
    calibMsg = 'Rumbo ajustado ' + (offset > 0 ? '+' : '') + offset + '°. Se guarda para la próxima vez.'
  }

  function cancelCalib() {
    stopEight?.()
    stopEight = null
    calib = 'none'
  }

  function draw() {
    raf = requestAnimationFrame(draw)
    const ctx = canvas?.getContext('2d')
    if (!ctx) return
    const dpr = window.devicePixelRatio || 1
    const w = canvas.clientWidth
    const h = canvas.clientHeight
    if (canvas.width !== Math.round(w * dpr) || canvas.height !== Math.round(h * dpr)) {
      canvas.width = Math.round(w * dpr)
      canvas.height = Math.round(h * dpr)
    }
    ctx.setTransform(dpr, 0, 0, dpr, 0, 0)
    ctx.clearRect(0, 0, w, h)
    if (!matrix || !video.videoWidth) return

    const view: View = {
      // La brújula da el norte magnético y el sol va respecto al geográfico: se gira la declinación y el ajuste.
      r: rotateHeading(matrix, -decl + offset),
      width: w,
      height: h,
      focal: coverFocal(video.videoWidth, video.videoHeight, w, h, fov),
      screenAngle: screen.orientation?.angle ?? 0,
    }

    // Horizonte y puntos cardinales
    ctx.lineWidth = 1.5
    ctx.strokeStyle = 'rgba(255,255,255,0.55)'
    ctx.setLineDash([6, 6])
    polyline(ctx, Array.from({ length: 181 }, (_, i) => project(i * 2, 0, view)))
    ctx.setLineDash([])
    ctx.font = '600 15px system-ui, sans-serif'
    ctx.textAlign = 'center'
    for (const [az, label] of [[0, 'N'], [45, 'NE'], [90, 'E'], [135, 'SE'], [180, 'S'], [225, 'SO'], [270, 'O'], [315, 'NO']] as [number, string][]) {
      const p = project(az, 0, view)
      if (!p.visible) continue
      ctx.fillStyle = az === 0 ? '#ff6b5b' : 'rgba(255,255,255,0.9)'
      ctx.fillText(label, p.x, p.y + 20)
    }

    // Trayectoria del sol del día elegido, con las horas en punto
    ctx.strokeStyle = '#f5a623'
    ctx.lineWidth = 3
    for (const seg of visibleSegments(path)) polyline(ctx, seg.map((p) => project(p.azimuth, p.altitude, view)))
    ctx.font = '600 12px system-ui, sans-serif'
    for (const p of path) {
      if (p.minutes % 60 || p.altitude < -1) continue
      const q = project(p.azimuth, p.altitude, view)
      if (!q.visible) continue
      ctx.fillStyle = '#f5a623'
      ctx.beginPath()
      ctx.arc(q.x, q.y, 4, 0, Math.PI * 2)
      ctx.fill()
      label(ctx, String(p.minutes / 60).padStart(2, '0') + 'h', q.x, q.y - 10)
    }

    if (calib === 'sun') {
      // Punto de mira en el centro: ahí hay que poner el sol de verdad.
      ctx.strokeStyle = '#fff'
      ctx.lineWidth = 2
      ctx.beginPath()
      ctx.arc(w / 2, h / 2, 22, 0, Math.PI * 2)
      ctx.moveTo(w / 2 - 36, h / 2)
      ctx.lineTo(w / 2 - 10, h / 2)
      ctx.moveTo(w / 2 + 10, h / 2)
      ctx.lineTo(w / 2 + 36, h / 2)
      ctx.moveTo(w / 2, h / 2 - 36)
      ctx.lineTo(w / 2, h / 2 - 10)
      ctx.moveTo(w / 2, h / 2 + 10)
      ctx.lineTo(w / 2, h / 2 + 36)
      ctx.stroke()
    }

    // El sol a la hora elegida (o una flecha hacia él si está fuera de la pantalla)
    if (sun) {
      const s = project(sun.azimuth, sun.altitude, view)
      const below = sun.altitude < 0
      if (s.visible) {
        ctx.fillStyle = below ? 'rgba(255,214,10,0.35)' : 'rgba(255,214,10,0.9)'
        ctx.strokeStyle = '#fff'
        ctx.lineWidth = 2
        ctx.beginPath()
        ctx.arc(s.x, s.y, 16, 0, Math.PI * 2)
        ctx.fill()
        ctx.stroke()
        label(ctx, formatMinutes(minutes), s.x, s.y - 24)
      } else {
        const e = edgePoint(s, w, h)
        ctx.save()
        ctx.translate(e.x, e.y)
        ctx.rotate(e.angle)
        ctx.fillStyle = below ? 'rgba(255,214,10,0.5)' : '#ffd60a'
        ctx.beginPath()
        ctx.moveTo(14, 0)
        ctx.lineTo(-10, -11)
        ctx.lineTo(-10, 11)
        ctx.closePath()
        ctx.fill()
        ctx.restore()
      }
    }
  }

  function polyline(ctx: CanvasRenderingContext2D, pts: ReturnType<typeof project>[]) {
    ctx.beginPath()
    let drawing = false
    for (const p of pts) {
      // Solo tramos delante de la cámara y no muy fuera de la pantalla (evita líneas cruzando todo).
      const ok = p.front && Math.abs(p.x) < 20000 && Math.abs(p.y) < 20000
      if (!ok) {
        drawing = false
        continue
      }
      if (drawing) ctx.lineTo(p.x, p.y)
      else ctx.moveTo(p.x, p.y)
      drawing = true
    }
    ctx.stroke()
  }

  function label(ctx: CanvasRenderingContext2D, text: string, x: number, y: number) {
    ctx.lineWidth = 3
    ctx.strokeStyle = 'rgba(0,0,0,0.7)'
    ctx.strokeText(text, x, y)
    ctx.fillStyle = '#fff'
    ctx.fillText(text, x, y)
  }

  onDestroy(() => {
    cancelAnimationFrame(raf)
    clearInterval(accTimer)
    stopEight?.()
    stopOrientation?.()
    stream?.getTracks().forEach((t) => t.stop())
  })
</script>

<div class="screen">
  <header class="bar">
    <a href="#/" class="back" aria-label="Volver al mapa">←</a>
    <div class="title">
      <strong>Sol en directo</strong>
      <small>
        {#if sun}
          ☀ {cardinal(sun.azimuth)} · {sun.azimuth.toFixed(0)}° · altura {sun.altitude.toFixed(0)}°
        {:else}
          apunta con la cámara
        {/if}
      </small>
    </div>
  </header>

  <div class="stage">
    <!-- svelte-ignore a11y_media_has_caption -->
    <video bind:this={video} playsinline muted></video>
    <canvas bind:this={canvas}></canvas>
    {#if phase === 'start'}
      <div class="intro">
        <p>
          Abre la cámara y verás encima dónde estará el sol y su recorrido, para el día y la hora que elijas. Sujeta el
          móvil en vertical, como para hacer una foto.
        </p>
        <button type="button" class="primary" onclick={begin}>Abrir cámara</button>
      </div>
    {/if}
    {#if error}<p class="warn overlay">{error}</p>{/if}
    {#if calib === 'eight'}
      <div class="calib">
        <div class="eight" aria-hidden="true">∞</div>
        <p>
          Mueve el móvil dibujando un ocho grande en el aire, girando la muñeca en todas direcciones, hasta llenar la
          barra. Lejos de metales, imanes y del coche.
        </p>
        <progress max="1" value={eightProgress}></progress>
        <button type="button" onclick={cancelCalib}>Cancelar</button>
      </div>
    {:else if calib === 'sun'}
      <div class="calib bottom">
        <p>Pon el sol de verdad dentro del círculo del centro (sin mirarlo directamente) y pulsa «Ya».</p>
        <div class="row">
          <button type="button" onclick={cancelCalib}>Cancelar</button>
          <button type="button" class="primary" onclick={fixSun}>Ya</button>
        </div>
      </div>
    {/if}
  </div>

  {#if phase === 'running' && lat != null && lon != null && day && calib === 'none'}
    <section class="sheet">
      <div class="handles">
        <button type="button" class="link" onclick={() => (showPanel = !showPanel)}>{showPanel ? 'Ocultar' : 'Día y hora'}</button>
        <button type="button" class="link" onclick={() => (showSettings = !showSettings)}>Ajustar</button>
      </div>
      {#if showSettings}
        <div class="settings">
          <div class="row wrap">
            <strong>Calibrar la brújula</strong>
            {#if accuracy != null}
              <span class="acc acc{accuracy}">precisión {['sin fiar', 'baja', 'media', 'alta'][accuracy] ?? '?'}</span>
            {/if}
          </div>
          <div class="row">
            <button type="button" onclick={startEight}>∞ Hacer el ocho</button>
            <button type="button" onclick={startSun}>☀ Con el sol</button>
          </div>
          {#if calibMsg}<p class="muted">{calibMsg}</p>{/if}
          <p class="muted">
            Si ahora mismo ves el sol y el dibujo no cae encima, corrige el rumbo (la brújula del móvil se desvía) y el
            campo de visión (si el recorrido sale más grande o más pequeño que la realidad).
          </p>
          <label>
            Rumbo: {offset > 0 ? '+' : ''}{offset}°
            <input type="range" min="-90" max="90" step="0.5" bind:value={offset} />
          </label>
          {#if offset}<button type="button" class="link" onclick={() => (offset = 0)}>Quitar el ajuste de rumbo</button>{/if}
          <label>
            Campo de visión: {fov}°
            <input type="range" min="40" max="100" step="1" bind:value={fov} />
          </label>
        </div>
      {/if}
      {#if showPanel}
        <SunControls bind:day bind:minutes {tz} {lat} {lon} onnow={setNow} />
      {/if}
    </section>
  {/if}
</div>

<style>
  .screen {
    height: 100dvh;
    display: flex;
    flex-direction: column;
  }
  .stage {
    position: relative;
    flex: 1;
    min-height: 0;
    background: #000;
    overflow: hidden;
  }
  video,
  canvas {
    position: absolute;
    inset: 0;
    width: 100%;
    height: 100%;
  }
  video {
    object-fit: cover;
  }
  .intro {
    position: absolute;
    inset: 0;
    display: grid;
    place-content: center;
    gap: 1rem;
    padding: 1.5rem;
    text-align: center;
    color: #fff;
  }
  .overlay {
    position: absolute;
    left: 0.75rem;
    right: 0.75rem;
    top: 0.75rem;
    background: rgba(0, 0, 0, 0.7);
    padding: 0.5rem 0.75rem;
    border-radius: 8px;
  }
  .back {
    font-size: 1.4rem;
    text-decoration: none;
    padding: 0 0.5rem;
  }
  .title {
    display: grid;
    min-width: 0;
  }
  .title small {
    opacity: 0.75;
  }
  .sheet {
    max-height: 48dvh;
    overflow-y: auto;
  }
  .handles {
    display: flex;
    justify-content: space-between;
    margin-bottom: 0.25rem;
  }
  .link {
    background: none;
    border: none;
    color: var(--accent);
    min-height: 32px;
    padding: 0;
  }
  .settings {
    display: grid;
    gap: 0.4rem;
    margin-bottom: 0.5rem;
  }
  .settings label {
    display: grid;
  }
  .settings input {
    width: 100%;
  }
  .muted {
    opacity: 0.75;
    font-size: 0.85rem;
  }
  .row {
    display: flex;
    gap: 0.5rem;
    align-items: center;
  }
  .row button {
    flex: 1;
  }
  .row.wrap {
    justify-content: space-between;
  }
  .acc {
    font-size: 0.8rem;
    padding: 0.1rem 0.5rem;
    border-radius: 8px;
    background: #555;
  }
  .acc0,
  .acc1 {
    background: #b3412f;
  }
  .acc2 {
    background: #a8761a;
  }
  .acc3 {
    background: #2e7d4f;
  }
  .calib {
    position: absolute;
    inset: 0;
    display: grid;
    place-content: center;
    gap: 1rem;
    padding: 1.5rem;
    text-align: center;
    color: #fff;
    background: rgba(0, 0, 0, 0.6);
  }
  .calib.bottom {
    inset: auto 0 0 0;
    background: rgba(0, 0, 0, 0.7);
  }
  .calib button:not(.primary) {
    color: var(--text);
  }
  .calib .row {
    justify-content: center;
  }
  .calib progress {
    width: 100%;
    height: 14px;
    accent-color: var(--accent);
  }
  .eight {
    font-size: 5rem;
    line-height: 1;
    animation: swing 2.4s ease-in-out infinite;
  }
  @keyframes swing {
    0%,
    100% {
      transform: rotate(-25deg) translateX(-20px);
    }
    50% {
      transform: rotate(25deg) translateX(20px);
    }
  }
</style>
