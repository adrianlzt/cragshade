import { describe, expect, it } from 'vitest'
import { locationFromRaw, parseXmpCoord } from './exif'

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
