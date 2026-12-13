// Modo «live»: proyectar el sol sobre la imagen de la cámara con la orientación del móvil.
//
// Marco de la Tierra: x = este, y = norte, z = arriba. Marco del móvil (W3C): x = derecha, y = arriba de la
// pantalla, z = hacia la cara; la cámara trasera mira a -z.

const RAD = Math.PI / 180

export type Mat3 = number[] // 9 elementos, por filas

/** Matriz móvil → Tierra a partir de alpha/beta/gamma (R = Rz(α)·Rx(β)·Ry(γ), como la especificación W3C). */
export function rotationMatrix(alpha: number, beta: number, gamma: number): Mat3 {
  const [a, b, g] = [alpha * RAD, beta * RAD, gamma * RAD]
  const cA = Math.cos(a), sA = Math.sin(a)
  const cB = Math.cos(b), sB = Math.sin(b)
  const cG = Math.cos(g), sG = Math.sin(g)
  return [
    cA * cG - sA * sB * sG, -sA * cB, cA * sG + sA * sB * cG,
    sA * cG + cA * sB * sG, cA * cB, sA * sG - cA * sB * cG,
    -cB * sG, sB, cB * cG,
  ]
}

/** Vector unitario (este, norte, arriba) hacia un azimut/altura en grados. */
export function direction(azimuth: number, altitude: number): [number, number, number] {
  const az = azimuth * RAD, alt = altitude * RAD
  return [Math.sin(az) * Math.cos(alt), Math.cos(az) * Math.cos(alt), Math.sin(alt)]
}

export interface View {
  /** Matriz móvil → Tierra (norte magnético si viene de la brújula). */
  r: Mat3
  width: number
  height: number
  /** Distancia focal en píxeles de pantalla. */
  focal: number
  /** screen.orientation.angle: 0 en vertical. */
  screenAngle: number
}

export interface Projected {
  x: number
  y: number
  /** Delante de la cámara. */
  front: boolean
  /** Dentro de la pantalla. */
  visible: boolean
}

/** Punto de pantalla de una dirección del cielo (azimut respecto al mismo norte que la matriz). */
export function project(azimuth: number, altitude: number, v: View): Projected {
  const d = direction(azimuth, altitude)
  const r = v.r
  // Móvil = Rᵀ · Tierra
  const dx = r[0] * d[0] + r[3] * d[1] + r[6] * d[2]
  const dy = r[1] * d[0] + r[4] * d[1] + r[7] * d[2]
  const dz = r[2] * d[0] + r[5] * d[1] + r[8] * d[2]
  const t = v.screenAngle * RAD
  const sx = dx * Math.cos(t) - dy * Math.sin(t)
  const sy = dx * Math.sin(t) + dy * Math.cos(t)
  const forward = -dz
  const front = forward > 1e-3
  const k = v.focal / Math.max(Math.abs(forward), 1e-3)
  // Detrás de la cámara se devuelve la dirección (para la flecha del borde), no un punto real.
  const x = v.width / 2 + sx * k * (front ? 1 : -1)
  const y = v.height / 2 - sy * k * (front ? 1 : -1)
  const visible = front && x >= 0 && x <= v.width && y >= 0 && y <= v.height
  return { x, y, front, visible }
}

/** Focal en píxeles de pantalla para un vídeo mostrado con object-fit: cover. fov: grados del lado largo del vídeo. */
export function coverFocal(videoW: number, videoH: number, screenW: number, screenH: number, fovLong: number): number {
  const scale = Math.max(screenW / videoW, screenH / videoH)
  const long = Math.max(videoW, videoH)
  return (long / 2 / Math.tan((fovLong / 2) * RAD)) * scale
}

/** Media exponencial de matrices (suaviza el temblor de los sensores; las entradas son continuas). */
export function smooth(prev: Mat3 | null, next: Mat3, k = 0.25): Mat3 {
  if (!prev) return next
  return prev.map((p, i) => p + (next[i] - p) * k)
}

/** Gira la matriz alrededor de la vertical (corrección de rumbo o declinación), en grados, horario. */
export function rotateHeading(r: Mat3, deg: number): Mat3 {
  // Tierra' = Rz(-deg) · Tierra: un azimut a pasa a verse en a - deg.
  const c = Math.cos(-deg * RAD), s = Math.sin(-deg * RAD)
  return [
    c * r[0] - s * r[3], c * r[1] - s * r[4], c * r[2] - s * r[5],
    s * r[0] + c * r[3], s * r[1] + c * r[4], s * r[2] + c * r[5],
    r[6], r[7], r[8],
  ]
}

/** Azimut (grados) hacia el que mira la cámara trasera, en el marco de la matriz. */
export function cameraAzimuth(r: Mat3): number {
  // Cámara = -z del móvil → en la Tierra: -(columna z) = (-r[2], -r[5], -r[8]) = (este, norte, arriba).
  const az = Math.atan2(-r[2], -r[5]) / RAD
  return (az + 360) % 360
}

/**
 * Ajuste de rumbo para que un astro en `azimuth` caiga en el centro de la pantalla con la matriz `r`
 * (calibrar apuntando la cámara al sol de verdad). Entre -180 y 180.
 */
export function offsetToCenter(r: Mat3, azimuth: number): number {
  const d = azimuth - cameraAzimuth(r)
  return ((((d + 180) % 360) + 360) % 360) - 180
}

/** Punto del borde de la pantalla en la dirección de un punto fuera de ella (para la flecha). */
export function edgePoint(p: Projected, width: number, height: number, margin = 28): { x: number; y: number; angle: number } {
  const cx = width / 2, cy = height / 2
  let dx = p.x - cx, dy = p.y - cy
  if (dx === 0 && dy === 0) dy = -1
  const sx = (cx - margin) / Math.abs(dx || 1e-9)
  const sy = (cy - margin) / Math.abs(dy || 1e-9)
  const s = Math.min(sx, sy)
  return { x: cx + dx * s, y: cy + dy * s, angle: Math.atan2(dy, dx) }
}
