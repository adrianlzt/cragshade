import { describe, expect, it } from 'vitest'
import { coverFocal, offsetToCenter, project, rotateHeading, rotationMatrix } from './live'

const view = (alpha: number, beta: number, gamma = 0) => ({
  r: rotationMatrix(alpha, beta, gamma),
  width: 400,
  height: 800,
  focal: 600,
  screenAngle: 0,
})

describe('proyección del modo live', () => {
  it('móvil vertical mirando al norte: el norte en el horizonte queda en el centro', () => {
    const p = project(0, 0, view(0, 90))
    expect(p.front).toBe(true)
    expect(p.x).toBeCloseTo(200, 6)
    expect(p.y).toBeCloseTo(400, 6)
  })
  it('lo que está al este sale a la derecha y lo alto, arriba', () => {
    const v = view(0, 90)
    expect(project(10, 0, v).x).toBeGreaterThan(200)
    expect(project(0, 10, v).y).toBeLessThan(400)
    expect(project(180, 0, v).front).toBe(false)
  })
  it('alpha = 90 (girado a la izquierda): mira al oeste', () => {
    const p = project(270, 0, view(90, 90))
    expect(p.x).toBeCloseTo(200, 6)
    expect(p.front).toBe(true)
  })
  it('corrección de rumbo: +10° desplaza el sol 10° a la izquierda', () => {
    const v = view(0, 90)
    const p = project(10, 0, { ...v, r: rotateHeading(v.r, 10) })
    expect(p.x).toBeCloseTo(200, 6)
  })
  it('calibrar con el sol: el ajuste calculado lo pone en el centro', () => {
    for (const [alpha, beta, gamma, sunAz, sunAlt] of [
      [0, 90, 0, 25, 20],
      [200, 110, 5, 150, 35],
      [90, 80, -10, 300, 5],
    ]) {
      const r = rotationMatrix(alpha, beta, gamma)
      const off = offsetToCenter(r, sunAz)
      const p = project(sunAz, sunAlt, { r: rotateHeading(r, off), width: 400, height: 800, focal: 600, screenAngle: 0 })
      expect(p.front).toBe(true)
      // Con gamma ≠ 0 la vertical de la pantalla está algo girada: tolerancia de unos píxeles.
      expect(Math.abs(p.x - 200)).toBeLessThan(gamma ? 60 : 1)
    }
  })
  it('focal con object-fit: cover', () => {
    // Vídeo vertical 1080×1920 en una pantalla 400×800: escala 400/1080·… = max(0.37, 0.4167)
    const f = coverFocal(1080, 1920, 400, 800, 90)
    expect(f).toBeCloseTo((1920 / 2) * (800 / 1920), 6)
  })
})
