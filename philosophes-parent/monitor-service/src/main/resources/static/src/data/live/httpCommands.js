/**
 * Commandes réelles : POST {baseUrl}/start | stop | reset (CONTRACT.md, section 3).
 * Respecte l'interface { start(), stop(), reset() } (Promises).
 */
export function createHttpCommands({ baseUrl }) {
  const post = async (name) => {
    const response = await fetch(`${baseUrl}/${name}`, { method: 'POST' });
    if (!response.ok) {
      throw new Error(`Commande "${name}" refusée (HTTP ${response.status})`);
    }
  };

  return {
    start: () => post('start'),
    stop: () => post('stop'),
    reset: () => post('reset'),
  };
}
