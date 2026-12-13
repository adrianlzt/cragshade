import { describe, expect, it } from 'vitest'
import { dmsCoord, locationFromRaw, parseXmpCoord } from './exif'

describe('ubicación de la foto', () => {
  it('usa el GPS del EXIF si lo hay', () => {
    expect(locationFromRaw({ GPSLatitude: [40, 25, 0.48] }, { latitude: 40.4168, longitude: -3.7038 })).toEqual({
      lat: 40.4168,
      lon: -3.7038,
    })
  })
  it('lee la ubicación del XMP cuando el EXIF no la trae', () => {
    // Así la devuelve exifr con xmp: true para un fichero con exif:GPSLatitude solo en el XMP.
    const loc = locationFromRaw({ GPSLatitude: '40,25.008N', GPSLongitude: '3,42.228W' }, undefined)
    expect(loc.lat).toBeCloseTo(40.4168, 4)
    expect(loc.lon).toBeCloseTo(-3.7038, 4)
    const ns = locationFromRaw({ exif: { GPSLatitude: '33,51,25.2S', GPSLongitude: '151,12,36E' } }, null)
    expect(ns.lat).toBeCloseTo(-33.857, 3)
    expect(ns.lon).toBeCloseTo(151.21, 3)
  })
  it('corrige los segundos mal guardados de las Photo Sphere del Pixel', () => {
    // Valores reales de una PHOTOSPHERE del Pixel 7: 39/1,46/1,355008000/1000 N y 2/1,51/1,250092000/1000 E.
    const loc = locationFromRaw(
      { GPSLatitude: [39, 46, 355008], GPSLatitudeRef: 'N', GPSLongitude: [2, 51, 250092], GPSLongitudeRef: 'E' },
      { latitude: 138.38, longitude: 72.32 },
    )
    expect(loc.lat).toBeCloseTo(39.77653, 4)
    expect(loc.lon).toBeCloseTo(2.85695, 4)
    expect(dmsCoord(['40/1', '25/1', '48/100'], 'S')).toBeCloseTo(-40.41680, 4)
  })
  it('sin ubicación → null', () => {
    expect(locationFromRaw({}, null)).toEqual({ lat: null, lon: null })
    expect(locationFromRaw({ GPSLatitude: 'basura', GPSLongitude: '3,42W' }, null)).toEqual({ lat: null, lon: null })
  })
  it('formatos de coordenada XMP', () => {
    expect(parseXmpCoord('40.5')).toBe(40.5)
    expect(parseXmpCoord('3,30W')).toBe(-3.5)
    expect(parseXmpCoord(undefined)).toBeNull()
  })
})
