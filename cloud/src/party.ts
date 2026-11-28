// Watch party on the account cloud, the same rooms and events as the native server's (server/.../WatchParties.kt), so
// the apps linked to the cloud can watch together. One Durable Object holds every room in memory: a private instance
// has few of them. Rooms are created and joined with a session (index.ts); the socket's only credential is the room
// token in `Sokoul-Party-Token`. Only the title travels (`sokoul:<kind>:<id>:<season>:<episode>`), never a stream.

import { ApiError, b64url, json, randomBytes } from './util';

const MAX_ROOMS = 100;
const MAX_ROOMS_PER_USER = 3;
const MAX_PARTICIPANTS = 20;
const MAX_MESSAGES = 100;
const MAX_CHAT = 500;
const MAX_NICKNAME = 32;
const MAX_TOKENS = 200;
const MAX_FRAME = 16 * 1024;
const SCHEDULE_DELAY_MS = 250;
const EMPTY_MS = 5 * 60_000;
const MAX_AGE_MS = 12 * 60 * 60_000;
const REASONS = new Set(['play', 'pause', 'seek', 'heartbeat', 'ended']);
const CODE_LETTERS = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789';
const SRC = /^sokoul:(movie|tv):\d{1,10}:\d{1,4}:\d{1,5}$/;
export const PARTY_TOKEN_HEADER = 'sokoul-party-token';

type Obj = Record<string, unknown>;

interface Viewer { id: string; nickname: string; joinedAt: number; socket: WebSocket }

interface Room {
  id: string; code: string; ownerUser: string; hostToken: string; maxParticipants: number;
  syncMode: 'classic' | 'pro'; media: Obj; createdAt: number;
  tokens: Map<string, string>; viewers: Viewer[]; messages: Obj[]; hostId: string | null; playback: Obj; emptySince: number | null;
}

const id = () => b64url(randomBytes(16));
const token = () => b64url(randomBytes(24));

function text(value: unknown, max: number): string | null {
  if (typeof value !== 'string') return null;
  // eslint-disable-next-line no-control-regex
  const clean = value.replace(/[\u0000-\u0009\u000b-\u001f\u007f]/g, '').trim().slice(0, max);
  return clean || null;
}

export function nickname(raw: unknown): string | null {
  if (typeof raw !== 'string') return null;
  // eslint-disable-next-line no-control-regex
  const clean = raw.replace(/[\u0000-\u001f\u007f]/g, '').trim().slice(0, MAX_NICKNAME);
  return clean || null;
}

function number(value: unknown): number | null {
  return typeof value === 'number' && Number.isFinite(value) && value >= 0 && value < 1e7 ? value : null;
}

/** Only a Sokoul title: its scheme, a title, an https poster, the kind and its numbers. */
export function media(o: unknown): Obj | null {
  const m = (o ?? {}) as Obj;
  const src = text(m.src, 64);
  if (!src || !SRC.test(src)) return null;
  const out: Obj = { src, title: text(m.title, 200) ?? 'Media', mediaType: m.mediaType === 'tv' ? 'tv' : 'movie' };
  const poster = text(m.poster, 512);
  if (poster?.startsWith('https://')) out.poster = poster;
  const mediaId = text(m.mediaId, 16);
  if (mediaId) out.mediaId = mediaId;
  const season = number(m.seasonNumber);
  if (season !== null) out.seasonNumber = Math.trunc(season);
  const episode = number(m.episodeNumber);
  if (episode !== null) out.episodeNumber = Math.trunc(episode);
  return out;
}

function code(): string {
  const bytes = randomBytes(6);
  return Array.from(bytes, (b) => CODE_LETTERS[b % CODE_LETTERS.length]).join('');
}

const frame = (event: string, data: unknown) => JSON.stringify({ event, data });

/** The rooms, kept by one Durable Object (`PARTIES`, name "rooms"). */
export class Parties {
  private rooms = new Map<string, Room>();

  constructor(_state: unknown, _env: unknown) {}

  async fetch(request: Request): Promise<Response> {
    const url = new URL(request.url);
    const now = Date.now();
    this.prune(now);
    try {
      if (url.pathname === '/create' && request.method === 'POST') {
        const body = (await request.json()) as Obj;
        return json(this.create(String(body.userId ?? ''), body, now));
      }
      if (url.pathname === '/join' && request.method === 'POST') {
        return json(this.join((await request.json()) as Obj));
      }
      if (url.pathname === '/size') return json({ size: this.rooms.size });
      const socket = /^\/socket\/([A-Za-z0-9_-]{1,64})$/.exec(url.pathname);
      if (socket && request.headers.get('upgrade')?.toLowerCase() === 'websocket') {
        return this.connect(socket[1], request.headers.get(PARTY_TOKEN_HEADER), url.searchParams.get('nickname'), now);
      }
    } catch (e) {
      if (e instanceof ApiError) return json({ error: e.code }, e.status);
      return json({ error: 'invalid_body' }, 400);
    }
    return json({ error: 'not_found' }, 404);
  }

  private create(userId: string, body: Obj, now: number) {
    const name = nickname(body.nickname);
    const clean = media(body.media);
    if (!userId || !name || !clean) throw new ApiError(400, 'invalid_request');
    if (this.rooms.size >= MAX_ROOMS) throw new ApiError(503, 'party_capacity');
    if ([...this.rooms.values()].filter((r) => r.ownerUser === userId).length >= MAX_ROOMS_PER_USER) throw new ApiError(429, 'too_many_parties');
    let roomCode = '';
    for (let i = 0; i < 20 && !roomCode; i++) {
      const c = code();
      if (![...this.rooms.values()].some((r) => r.code === c)) roomCode = c;
    }
    if (!roomCode) throw new ApiError(503, 'party_capacity');
    const max = typeof body.maxParticipants === 'number' ? body.maxParticipants : 10;
    const room: Room = {
      id: id(), code: roomCode, ownerUser: userId, hostToken: token(),
      maxParticipants: Math.min(MAX_PARTICIPANTS, Math.max(2, Math.trunc(max))),
      syncMode: body.syncMode === 'pro' ? 'pro' : 'classic', media: clean, createdAt: now,
      tokens: new Map(), viewers: [], messages: [], hostId: null,
      playback: playback(false, number((body.media as Obj | undefined)?.position) ?? 0, now, 'system'), emptySince: now,
    };
    this.rooms.set(room.id, room);
    return { success: true, roomId: room.id, roomCode, token: room.hostToken, nickname: name };
  }

  private join(body: Obj) {
    const name = nickname(body.nickname);
    if (!name) throw new ApiError(400, 'invalid_request');
    const wanted = String(body.roomCode ?? '').trim().toUpperCase().slice(0, 6);
    const room = [...this.rooms.values()].find((r) => r.code === wanted);
    if (!room) throw new ApiError(404, 'party_not_found');
    if (room.viewers.length >= room.maxParticipants) throw new ApiError(409, 'party_full');
    if (room.tokens.size >= MAX_TOKENS) room.tokens.delete(room.tokens.keys().next().value!);
    const t = token();
    room.tokens.set(t, name);
    return { success: true, roomId: room.id, roomCode: room.code, token: t, nickname: name };
  }

  private connect(roomId: string, roomToken: string | null, asked: string | null, now: number): Response {
    const pair = new WebSocketPair();
    const [client, server] = [pair[0], pair[1]];
    server.accept();
    const room = this.rooms.get(roomId);
    const isHost = !!room && !!roomToken && equal(roomToken, room.hostToken);
    const guest = !!room && !!roomToken && room.tokens.has(roomToken);
    const problem = !room ? 'Invalid room ID'
      : !isHost && !guest ? 'Unauthorized: missing or invalid room token'
      : !isHost && room.viewers.length >= room.maxParticipants ? 'This watch party is full.' : null;
    if (problem || !room) {
      server.send(frame('error', { message: problem }));
      server.close(1008, 'refused');
      return new Response(null, { status: 101, webSocket: client });
    }
    const viewer: Viewer = { id: id(), nickname: nickname(asked) ?? room.tokens.get(roomToken!) ?? 'Invité', joinedAt: now, socket: server };
    if (isHost) room.hostId = viewer.id;
    room.viewers.push(viewer);
    room.emptySince = null;
    this.joined(room, viewer);
    server.addEventListener('message', (event) => {
      if (typeof event.data !== 'string' || event.data.length > MAX_FRAME) return;
      let o: Obj;
      try { o = JSON.parse(event.data); } catch { return; }
      if (typeof o?.event !== 'string') return;
      this.handle(room.id, viewer, o.event, (o.data && typeof o.data === 'object' ? o.data : {}) as Obj);
    });
    const gone = () => this.left(room.id, viewer);
    server.addEventListener('close', gone);
    server.addEventListener('error', gone);
    return new Response(null, { status: 101, webSocket: client });
  }

  private joined(room: Room, v: Viewer) {
    this.broadcast(room, 'room:info', info(room));
    this.broadcast(room, 'room:participants', participants(room));
    this.broadcast(room, 'room:chat', this.message(room, system(`${v.nickname} a rejoint la Watch Party.`)));
    send(v, 'room:playback', room.playback);
    for (const m of room.messages) send(v, 'room:chat', m);
  }

  private left(roomId: string, v: Viewer) {
    const room = this.rooms.get(roomId);
    if (!room) return;
    const i = room.viewers.indexOf(v);
    if (i < 0) return;
    room.viewers.splice(i, 1);
    this.broadcast(room, 'room:chat', this.message(room, system(`${v.nickname} a quitté la Watch Party.`)));
    if (room.hostId === v.id) {
      const next = [...room.viewers].sort((a, b) => a.joinedAt - b.joinedAt)[0];
      room.hostId = next?.id ?? null;
      if (next) this.broadcast(room, 'room:chat', this.message(room, system(`${next.nickname} est maintenant l'hôte de la Watch Party.`)));
    }
    if (room.viewers.length === 0) room.emptySince = Date.now();
    else this.broadcast(room, 'room:participants', participants(room));
  }

  private handle(roomId: string, v: Viewer, event: string, data: Obj) {
    const room = this.rooms.get(roomId);
    if (!room || !room.viewers.includes(v)) return;
    const host = room.hostId === v.id;
    const now = Date.now();
    switch (event) {
      case 'chat:message': {
        const t = text(data.text, MAX_CHAT);
        if (!t) return;
        this.broadcast(room, 'room:chat', this.message(room, {
          id: id(), senderId: v.id, senderNickname: v.nickname, text: t, timestamp: now, type: 'chat',
        }));
        return;
      }
      case 'playback:update': {
        if (!host) return;
        const update = playback(data.isPlaying === true, number(data.position) ?? 0, now, v.id);
        const reason = typeof data.reason === 'string' && REASONS.has(data.reason) ? data.reason : 'heartbeat';
        room.playback = update;
        this.broadcast(room, 'playback:state', update, v);
        if (room.syncMode === 'pro' && reason !== 'heartbeat') {
          this.broadcast(room, 'playback:schedule', {
            action: reason === 'ended' ? 'pause' : reason, position: update.position,
            scheduledAt: now + SCHEDULE_DELAY_MS, serverNow: now, updatedBy: v.id,
          }, v);
        }
        return;
      }
      case 'sync:setMode': {
        const mode = data.mode;
        if (!host || (mode !== 'classic' && mode !== 'pro') || mode === room.syncMode) return;
        room.syncMode = mode;
        this.broadcast(room, 'room:chat', this.message(room, system(mode === 'pro'
          ? 'Sync Pro activé par l’hôte. La synchronisation avancée est maintenant active.'
          : 'Le mode de synchronisation classique a été réactivé par l’hôte.')));
        this.broadcast(room, 'sync:modeChanged', { mode, changedBy: v.id });
        this.broadcast(room, 'room:info', info(room));
        return;
      }
      case 'sync:probe': {
        const out: Obj = { probeId: text(data.probeId, 32), serverReceivedAt: now, serverSentAt: Date.now() };
        if (data.clientSentAt !== undefined) out.clientSentAt = data.clientSentAt;
        send(v, 'sync:probeResult', out);
        return;
      }
      case 'media:change': {
        if (!host) return;
        const clean = media(data);
        if (!clean) return;
        room.media = clean;
        room.playback = playback(false, 0, now, v.id);
        this.broadcast(room, 'media:updated', room.media);
        this.broadcast(room, 'playback:state', room.playback);
        this.broadcast(room, 'room:info', info(room));
      }
    }
  }

  private message(room: Room, m: Obj): Obj {
    room.messages.push(m);
    while (room.messages.length > MAX_MESSAGES) room.messages.shift();
    return m;
  }

  private broadcast(room: Room, event: string, data: unknown, except?: Viewer) {
    const f = frame(event, data);
    for (const v of room.viewers) if (v !== except) deliver(v, f);
  }

  /** Empty rooms go after five minutes, every room after twelve hours. */
  private prune(now: number) {
    for (const [key, r] of this.rooms) {
      if ((r.emptySince !== null && now - r.emptySince > EMPTY_MS) || now - r.createdAt > MAX_AGE_MS) this.rooms.delete(key);
    }
  }
}

function deliver(v: Viewer, f: string) {
  try { v.socket.send(f); } catch { /* closed: its close event removes it */ }
}
const send = (v: Viewer, event: string, data: unknown) => deliver(v, frame(event, data));

function playback(isPlaying: boolean, position: number, updatedAt: number, updatedBy: string): Obj {
  return { isPlaying, position, updatedAt, updatedBy };
}

function participants(room: Room) {
  return room.viewers.map((v) => ({ id: v.id, nickname: v.nickname, isHost: v.id === room.hostId, joinedAt: v.joinedAt }));
}

function info(room: Room) {
  const o: Obj = {
    id: room.id, code: room.code, maxParticipants: room.maxParticipants, syncMode: room.syncMode,
    media: room.media, createdAt: room.createdAt, participants: participants(room),
  };
  if (room.hostId) o.hostId = room.hostId;
  return o;
}

function system(t: string): Obj {
  return { id: id(), senderId: 'system', senderNickname: 'Watch Party', text: t, timestamp: Date.now(), type: 'system' };
}

function equal(a: string, b: string): boolean {
  if (a.length !== b.length) return false;
  let diff = 0;
  for (let i = 0; i < a.length; i++) diff |= a.charCodeAt(i) ^ b.charCodeAt(i);
  return diff === 0;
}
