import exifr from 'exifr'
import type { PanoData } from '@photo-sphere-viewer/core'

export interface PhotoMeta {
  lat: number | null
  lon: number | null
  alt: number | null
  /** 'YYYY:MM:DD HH:MM:SS' tal cual viene (sin zona), se interpreta luego con la zona del lugar. */
  dateRaw: string | null
  dateOffset: string | null
  /** Rumbo del centro según el móvil (GPano:PoseHeadingDegrees), poco fiable. */
  poseHeading: number | null
  /** Recorte si la panorámica es parcial (GPano). Null si es completa o no hay datos. */
  panoData: PanoData | null
  isGPano: boolean
  width: number
  height: number
}

type Raw = Record<string, unknown>

function num(v: unknown): number | null {
  const n = typeof v === 'string' ? parseFloat(v) : typeof v === 'number' ? v : NaN
  return Number.isFinite(n) ? n : null
}

function str(v: unknown): string | null {
  if (typeof v === 'string') return v
  return null
}

/** Lee los campos GPano estén en `raw.GPano` (segmentos XMP separados) o fusionados en la raíz. */
function gpano(raw: Raw, key: string): unknown {
  const ns = raw.GPano as Raw | undefined
  return ns?.[key] ?? raw[key]
}

/**
 * Coordenada XMP de EXIF ("40,25.008N", "40,25,0.48N" o "40.4168"), como la escriben algunas apps de
 * panorámicas que guardan la ubicación solo en el XMP y no en el EXIF.
 */
export function parseXmpCoord(v: unknown): number | null {
  if (typeof v === 'number') return Number.isFinite(v) ? v : null
  if (typeof v !== 'string') return null
  const m = v.trim().match(/^(-?[\d.]+)(?:,([\d.]+))?(?:,([\d.]+))?\s*([NSEW])?$/i)
  if (!m) return null
  const value = parseFloat(m[1]) + (m[2] ? parseFloat(m[2]) / 60 : 0) + (m[3] ? parseFloat(m[3]) / 3600 : 0)
  if (!Number.isFinite(value)) return null
  return m[4] && /[SW]/i.test(m[4]) ? -value : value
}

/** Número EXIF que puede venir como racional en texto ("6500/10"). */
function rational(v: unknown): number | null {
  if (typeof v === 'string' && v.includes('/')) {
    const [a, b] = v.split('/').map(Number)
    return b ? a / b : null
  }
  return num(v)
}

/**
 * Grados, minutos y segundos del EXIF ([39, 46, 35.5]) a grados decimales. Las Photo Sphere del Pixel guardan los
 * segundos con el denominador mal (355008000/1000 en vez de /10000000 → 355008 «segundos»), así que un minuto o
 * segundo ≥ 60 se divide por 10 hasta que vuelve a tener sentido.
 */
export function dmsCoord(v: unknown, ref: unknown): number | null {
  if (!Array.isArray(v) || v.length === 0) return null
  const parts = v.map(rational)
  if (parts.some((p) => p == null || p < 0)) return null
  const [d, m = 0, s = 0] = (parts as number[]).map((p, i) => {
    if (i === 0) return p
    while (p >= 60) p /= 10
    return p
  })
  const value = d + m / 60 + s / 3600
  if (!Number.isFinite(value)) return null
  return typeof ref === 'string' && /^[SW]/i.test(ref) ? -value : value
}

const inRange = (lat: number | null, lon: number | null) =>
  lat != null && lon != null && Math.abs(lat) <= 90 && Math.abs(lon) <= 180

/** Ubicación: la del EXIF y, si no hay, la del XMP (exif:GPSLatitude / exif:GPSLongitude). */
export function locationFromRaw(raw: Raw, gps: { latitude: number; longitude: number } | null | undefined) {
  // Primero los grados/minutos/segundos en bruto, que se pueden corregir (ver dmsCoord).
  const dLat = dmsCoord(raw.GPSLatitude, raw.GPSLatitudeRef)
  const dLon = dmsCoord(raw.GPSLongitude, raw.GPSLongitudeRef)
  if (inRange(dLat, dLon) && !(dLat === 0 && dLon === 0)) return { lat: dLat, lon: dLon }
  if (
    gps &&
    Number.isFinite(gps.latitude) &&
    Number.isFinite(gps.longitude) &&
    Math.abs(gps.latitude) <= 90 &&
    Math.abs(gps.longitude) <= 180
  ) {
    return { lat: gps.latitude, lon: gps.longitude }
  }
  const exifNs = raw.exif as Raw | undefined
  const lat = parseXmpCoord(exifNs?.GPSLatitude ?? raw.GPSLatitude)
  const lon = parseXmpCoord(exifNs?.GPSLongitude ?? raw.GPSLongitude)
  if (lat == null || lon == null || Math.abs(lat) > 90 || Math.abs(lon) > 180) return { lat: null, lon: null }
  return { lat, lon }
}

export function imageSize(url: string): Promise<{ width: number; height: number }> {
  return new Promise((resolve, reject) => {
    const img = new Image()
    img.onload = () => resolve({ width: img.naturalWidth, height: img.naturalHeight })
    img.onerror = () => reject(new Error('No se pudo leer la imagen'))
    img.src = url
  })
}

export function panoDataFromRaw(raw: Raw): PanoData | null {
  const fullWidth = num(gpano(raw, 'FullPanoWidthPixels'))
  const fullHeight = num(gpano(raw, 'FullPanoHeightPixels'))
  const croppedWidth = num(gpano(raw, 'CroppedAreaImageWidthPixels'))
  const croppedHeight = num(gpano(raw, 'CroppedAreaImageHeightPixels'))
  const croppedX = num(gpano(raw, 'CroppedAreaLeftPixels')) ?? 0
  const croppedY = num(gpano(raw, 'CroppedAreaTopPixels')) ?? 0
  if (!fullWidth || !fullHeight || !croppedWidth || !croppedHeight) return null
  if (croppedWidth === fullWidth && croppedHeight === fullHeight) return null
  return { isEquirectangular: true, fullWidth, fullHeight, croppedWidth, croppedHeight, croppedX, croppedY }
}

export async function readPhotoMeta(file: File, url: string): Promise<PhotoMeta> {
  let raw: Raw = {}
  try {
    // reviveValues: false → fechas como texto, para interpretarlas en la zona del lugar.
    raw = ((await exifr.parse(file, { xmp: true, gps: true, reviveValues: false, translateValues: false })) ??
      {}) as Raw
  } catch {
    raw = {}
  }
  let gps: { latitude: number; longitude: number } | null = null
  try {
    gps = (await exifr.gps(file)) ?? null
  } catch {
    gps = null
  }
  const { width, height } = await imageSize(url)
  const { lat, lon } = locationFromRaw(raw, gps)
  return {
    lat,
    lon,
    alt: rational(raw.GPSAltitude),
    dateRaw: str(raw.DateTimeOriginal) ?? str(raw.CreateDate) ?? str(raw.DateTime),
    dateOffset: str(raw.OffsetTimeOriginal) ?? str(raw.OffsetTime),
    poseHeading: num(gpano(raw, 'PoseHeadingDegrees')),
    panoData: panoDataFromRaw(raw),
    isGPano: gpano(raw, 'ProjectionType') === 'equirectangular',
    width,
    height,
  }
}

/** Una panorámica válida: 2:1 completa, o parcial con datos GPano. */
export function looksEquirectangular(meta: PhotoMeta): boolean {
  if (meta.panoData) return true
  return Math.abs(meta.width / meta.height - 2) < 0.05
}
