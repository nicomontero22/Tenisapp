/** ¿La URL actual viene de un aviso? (/avisos abre la bandeja; /?ver=... una pestaña de Reservas.) */
export function rutaDeAviso(loc = typeof window !== 'undefined' ? window.location : null) {
  if (!loc) return false;
  return loc.pathname === '/avisos' || new URLSearchParams(loc.search || '').has('ver');
}
