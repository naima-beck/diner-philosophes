import { createHttpCommands } from '../data/live/httpCommands.js';
import { createSseSource } from '../data/live/sseSource.js';

/**
 * Choisit la source de données et les commandes selon les flags de ENV.
 * Le dossier mocks/ n'est chargé que si un flag le demande : on peut le supprimer
 * sans casser le mode réel.
 *
 * @returns {Promise<{ source: object, commands: object }>}
 */
export async function createDataLayer(env) {
  const useMockData = env.DATA_SOURCE === 'mock';
  const useMockCommands = env.COMMAND_TARGET === 'mock';

  let mock = null;
  if (useMockData || useMockCommands) {
    const { createMockBackend } = await import('../mocks/index.js');
    mock = createMockBackend({ tickMs: env.MOCK_TICK_MS, autostart: env.MOCK_AUTOSTART });
  }

  if (useMockData !== useMockCommands) {
    console.warn(
      `[env] configuration mixte (DATA_SOURCE=${env.DATA_SOURCE}, COMMAND_TARGET=${env.COMMAND_TARGET}) : ` +
        'les boutons et le flux ne parlent pas au même système.',
    );
  }

  return {
    source: useMockData ? mock.source : createSseSource({ url: env.STREAM_URL }),
    commands: useMockCommands ? mock.commands : createHttpCommands({ baseUrl: env.COMMAND_BASE_URL }),
  };
}
