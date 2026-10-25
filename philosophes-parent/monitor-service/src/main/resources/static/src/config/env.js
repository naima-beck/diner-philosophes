/**
 * Configuration d'environnement du dashboard.
 *
 * Chaque brique se branche ou se débranche indépendamment des autres grâce à ces flags.
 * Pour tester sans modifier ce fichier (donc sans gêner les autres), surcharge dans l'URL :
 *   http://localhost:8080/?DATA_SOURCE=sse&COMMAND_TARGET=http&DEBUG_LOG=true
 */

const DEFAULTS = {
  // --- Branchements ---
  DATA_SOURCE: 'mock',      // 'mock' : données factices | 'sse' : flux du monitor-service
  COMMAND_TARGET: 'mock',   // 'mock' : boutons simulés  | 'http' : POST /api/command/*

  // --- Adresses (utilisées uniquement par les modes réels) ---
  STREAM_URL: '/api/stream',
  COMMAND_BASE_URL: '/api/command',

  // --- Simulation (utilisée uniquement par les modes mock) ---
  MOCK_AUTOSTART: true,
  MOCK_TICK_MS: 4000,

  // --- Interface et diagnostic ---
  MAX_HISTORY: 200,
  VALIDATE_EVENTS: true,    // rejette (avec un warning) les messages qui violent CONTRACT.md
  DEBUG_LOG: false,
};

/** Flags modifiables via l'URL, avec leur règle de validation. */
const OVERRIDABLE = {
  DATA_SOURCE: { type: 'enum', values: ['mock', 'sse'] },
  COMMAND_TARGET: { type: 'enum', values: ['mock', 'http'] },
  MOCK_AUTOSTART: { type: 'bool' },
  MOCK_TICK_MS: { type: 'int', min: 200 },
  VALIDATE_EVENTS: { type: 'bool' },
  DEBUG_LOG: { type: 'bool' },
};

function coerce(rule, raw) {
  switch (rule.type) {
    case 'enum':
      return rule.values.includes(raw) ? raw : undefined;
    case 'bool':
      return raw === 'true' ? true : raw === 'false' ? false : undefined;
    case 'int': {
      const n = Number.parseInt(raw, 10);
      return Number.isFinite(n) && n >= (rule.min ?? -Infinity) ? n : undefined;
    }
    default:
      return undefined;
  }
}

function readOverrides(search) {
  const params = new URLSearchParams(search);
  const overrides = {};
  for (const [key, rule] of Object.entries(OVERRIDABLE)) {
    if (!params.has(key)) continue;
    const value = coerce(rule, params.get(key));
    if (value === undefined) {
      console.warn(`[env] valeur ignorée : ${key}=${params.get(key)}`);
    } else {
      overrides[key] = value;
    }
  }
  return overrides;
}

export const ENV = Object.freeze({
  ...DEFAULTS,
  ...readOverrides(globalThis.location?.search ?? ''),
});
