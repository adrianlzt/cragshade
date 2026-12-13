// App Android (android/ en el repo): la web dentro de un WebView que sí puede leer la ubicación de las fotos.
// Android borra el GPS de las fotos que se entregan a un navegador (selector de fotos del sistema); una app
// con el permiso ACCESS_MEDIA_LOCATION puede pedir el original.

export const APK_URL = '/cragshade.apk'

/** Dentro de la app (añade "CragShadeApp/<versión>" al user agent). */
export function inApp(): boolean {
  return typeof navigator !== 'undefined' && /CragShadeApp\//.test(navigator.userAgent)
}

/** Navegador de Android, donde merece la pena ofrecer la app. */
export function androidBrowser(): boolean {
  return typeof navigator !== 'undefined' && /Android/i.test(navigator.userAgent) && !inApp()
}
