// The streaming-site policy (openspec/changes/provider-policy), the same rule as the PC server's ProviderPolicy:
// each site whose right to distribute is not established is off, owner-only (default) or open to all; the apps
// read /api/providers/allowed and keep only what the caller may use. The cloud never calls these sites.
import { ApiError, type Env } from './util';
import { requireOwner, type Principal, type Role } from './accounts';

type Access = 'off' | 'owner' | 'all';

/** The gated sites, by the id the apps use (display name lower-cased, letters and digits only). */
export const GATED: { id: string; name: string }[] = [
  { id: 'purstream', name: 'PurStream' },
  { id: 'coflix', name: 'Coflix' },
  { id: 'fstream', name: 'FStream' },
  { id: 'voirdrama', name: 'VoirDrama' },
  { id: 'animesama', name: 'AnimeSama' },
  { id: 'streamed', name: 'Sports streams' },
];

const allows = (access: Access, role: Role) => access === 'all' || (access === 'owner' && role === 'owner');

async function policy(env: Env): Promise<Map<string, Access>> {
  const { results } = await env.DB.prepare('SELECT provider, access FROM provider_policy').all<{ provider: string; access: Access }>();
  return new Map(results.map((r) => [r.provider, r.access]));
}

/** What the caller may use: each gated site, and the rule for a site this list does not know (owner only). */
export async function allowedFor(env: Env, role: Role) {
  const p = await policy(env);
  const sources: Record<string, boolean> = {};
  for (const g of GATED) sources[g.id] = allows(p.get(g.id) ?? 'owner', role);
  return { sources, unknownAllowed: role === 'owner' };
}

/** The owner's view: every gated site with its access. */
export async function list(env: Env, me: Principal) {
  requireOwner(me);
  const p = await policy(env);
  return { providers: GATED.map((g) => ({ ...g, access: p.get(g.id) ?? 'owner' })) };
}

export async function set(env: Env, me: Principal, id: string, access: unknown, now: number): Promise<void> {
  requireOwner(me);
  if (!GATED.some((g) => g.id === id)) throw new ApiError(404, 'not_found');
  if (access !== 'off' && access !== 'owner' && access !== 'all') throw new ApiError(400, 'invalid_access');
  await env.DB.prepare(
    'INSERT INTO provider_policy (provider, access, updated_at) VALUES (?, ?, ?) ' +
      'ON CONFLICT(provider) DO UPDATE SET access = excluded.access, updated_at = excluded.updated_at',
  ).bind(id, access, now).run();
}
