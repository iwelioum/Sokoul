import { describe, expect, it } from 'vitest';
import { E, call, linkedDevice, ownerAndMember } from './helpers';
import { route } from '../src/index';
import { media } from '../src/party';

const MEDIA = { src: 'sokoul:tv:1396:1:2', title: 'Breaking Bad', mediaType: 'tv', mediaId: '1396', seasonNumber: 1, episodeNumber: 2, position: 30 };

/** A viewer's socket: every frame it gets, in order, and a way to wait for the next one of an event. */
async function open(roomId: string, roomToken: string, nickname: string) {
  const r = await route(new Request(`https://account.example/api/party/${roomId}/socket?nickname=${nickname}`, {
    headers: { upgrade: 'websocket', 'sokoul-party-token': roomToken },
  }), E, Date.now());
  const ws = r.webSocket!;
  expect(ws).toBeTruthy();
  ws.accept();
  const frames: { event: string; data: any }[] = [];
  const waiting: (() => void)[] = [];
  ws.addEventListener('message', (e) => {
    frames.push(JSON.parse(e.data as string));
    waiting.splice(0).forEach((w) => w());
  });
  let read = 0;
  return {
    send: (event: string, data: unknown) => ws.send(JSON.stringify({ event, data })),
    async next(event: string): Promise<any> {
      const deadline = Date.now() + 3000;
      for (;;) {
        while (read < frames.length) {
          const f = frames[read++];
          if (f.event === event) return f.data;
        }
        if (Date.now() > deadline) throw new Error(`no ${event}`);
        await new Promise<void>((resolve) => { waiting.push(resolve); setTimeout(resolve, 100); });
      }
    },
    close: () => ws.close(1000),
  };
}

describe('the watch party', () => {
  it('lets a device create a room, another join by code, and follows the host', async () => {
    const { member } = await ownerAndMember();
    const tv = await linkedDevice('owner@example.com');
    const created = await call('POST', '/api/party/create', { token: tv, body: { nickname: 'Ana', media: MEDIA, syncMode: 'pro' } });
    expect(created.status).toBe(200);
    const joined = await call('POST', '/api/party/join', { token: member, body: { roomCode: created.body.roomCode.toLowerCase(), nickname: 'Sam' } });
    expect(joined.body.roomId).toBe(created.body.roomId);

    const host = await open(created.body.roomId, created.body.token, 'Ana');
    expect((await host.next('room:info')).media.src).toBe('sokoul:tv:1396:1:2');
    expect((await host.next('room:playback')).position).toBe(30);
    const guest = await open(joined.body.roomId, joined.body.token, 'Sam');
    expect((await host.next('room:participants')).map((p: any) => p.nickname)).toEqual(['Ana', 'Sam']);
    await guest.next('room:playback');

    host.send('playback:update', { isPlaying: true, position: 42.5, reason: 'play' });
    expect(await guest.next('playback:state')).toMatchObject({ isPlaying: true, position: 42.5 });
    expect((await guest.next('playback:schedule')).action).toBe('play');

    guest.send('chat:message', { text: 'Salut' });
    let chat = await host.next('room:chat');
    while (chat.type === 'system') chat = await host.next('room:chat');
    expect(chat).toMatchObject({ text: 'Salut', senderNickname: 'Sam' });

    guest.send('sync:probe', { probeId: '7', clientSentAt: 1 });
    expect((await guest.next('sync:probeResult')).probeId).toBe('7');
    host.send('media:change', { src: 'sokoul:tv:1396:1:3', title: 'Breaking Bad', mediaType: 'tv' });
    expect((await guest.next('media:updated')).src).toBe('sokoul:tv:1396:1:3');
    guest.close();
    host.close();
  });

  it('needs a session to make or join a room, a Sokoul title, and the room token to enter', async () => {
    expect((await call('POST', '/api/party/create', { body: { nickname: 'Ana', media: MEDIA } })).status).toBe(401);
    const { owner } = await ownerAndMember();
    expect((await call('POST', '/api/party/create', { token: owner, body: { nickname: 'Ana', media: { src: 'https://example.com/f.mp4' } } })).status).toBe(400);
    expect((await call('POST', '/api/party/join', { token: owner, body: { roomCode: 'ZZZZZZ', nickname: 'Sam' } })).status).toBe(404);
    const room = await call('POST', '/api/party/create', { token: owner, body: { nickname: 'Ana', media: MEDIA } });
    const intruder = await open(room.body.roomId, 'not-the-token', 'X');
    expect((await intruder.next('error')).message).toMatch(/^Unauthorized/);
    expect(media({ src: 'sokoul:tv:1:1:1', poster: 'http://plain.example/p.jpg' })!.poster).toBeUndefined();
  });
});
