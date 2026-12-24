import { afterEach, beforeEach, describe, expect, it, spyOn } from 'bun:test';
import { join } from 'node:path';
import {
  bearer,
  pairPhone,
  sendPhoto,
  testPhotoId,
} from '@glimpse/server/testing';
import {
  failureOf,
  fixture,
  runOk,
  runtimeDirectory,
  setUp,
  tearDown,
} from './command-fixtures.ts';

let phone: string;

beforeEach(async () => {
  await setUp(spyOn);
  phone = (await pairPhone(fixture.server)).token;
});
afterEach(tearDown);

const first = testPhotoId(1);
const second = testPhotoId(2);
const third = testPhotoId(3);
const badGateway = 502;

const previewOf = (id: string) =>
  join(runtimeDirectory(), 'glimpse', 'previews', `${id}.jpg`);

const waitRequests = () =>
  fixture.sent.filter((sent) => sent.path.startsWith('/v1/photos/wait'));

describe('glimpse wait', () => {
  it('returns a photo sent while it waits, with its preview', async () => {
    const waiting = runOk('wait', '--settle', '0');
    await Bun.sleep(100);
    await sendPhoto(fixture.server, phone, first, { note: 'the receipt' });
    const output = await waiting;
    expect(output).toMatchObject({
      timedOut: false,
      photos: [{ id: first, note: 'the receipt', preview: previewOf(first) }],
    });
    expect(await Bun.file(previewOf(first)).exists()).toBe(true);
  });

  it('returns at once a photo taken shortly before', async () => {
    await sendPhoto(fixture.server, phone, first);
    const output = await runOk('wait', '--settle', '0');
    expect(output.photos.map((photo: { id: string }) => photo.id)).toEqual([
      first,
    ]);
  });

  it('skips photos an agent already looked at', async () => {
    await sendPhoto(fixture.server, phone, first);
    await runOk('preview', first);
    const output = await runOk('wait', '--timeout', '0');
    expect(output.photos).toEqual([]);
  });

  it('says how to go on when the time is up', async () => {
    const output = await runOk('wait', '--timeout', '0', '--since', '1h');
    expect(output.timedOut).toBe(true);
    expect(output.photos).toEqual([]);
    expect(output.next).toContain('glimpse wait --since 20');
  });

  it('keeps listening for the next page of a scan', async () => {
    const waiting = runOk('wait', '--settle', '2');
    await Bun.sleep(100);
    await sendPhoto(fixture.server, phone, first);
    await Bun.sleep(500);
    await sendPhoto(fixture.server, phone, second);
    const output = await waiting;
    expect(output.photos.map((photo: { id: string }) => photo.id)).toEqual([
      first,
      second,
    ]);
  });

  it('stops listening for more photos when the time is up', async () => {
    await sendPhoto(fixture.server, phone, first);
    const started = Date.now();
    const output = await runOk('wait', '--timeout', '1', '--settle', '30');
    expect(Date.now() - started).toBeLessThan(5000);
    expect(output.photos.map((photo: { id: string }) => photo.id)).toEqual([
      first,
    ]);
  });

  it('uses one waiter for all its requests', async () => {
    await runOk('wait', '--timeout', '0');
    const waiters = new Set(
      waitRequests().map((sent) =>
        new URL(sent.path, 'https://x').searchParams.get('waiter'),
      ),
    );
    expect(waiters.size).toBe(1);
  });

  it('refuses a timeout over ten minutes', async () => {
    const failure = await failureOf('wait', '--timeout', '601');
    expect(failure._tag).toBe('InvalidInput');
  });
});

/** Saves a note on a photo the way the phone does, and gives the status. */
const addNote = async (id: string, note: string) =>
  (
    await fixture.server.fetch(`/v1/photos/${id}`, {
      method: 'PATCH',
      headers: { ...bearer(phone), 'content-type': 'application/json' },
      body: JSON.stringify({ note }),
    })
  ).status;

describe('glimpse wait, while previews download', () => {
  it('returns the other photos when one preview fails, and which one failed', async () => {
    await sendPhoto(fixture.server, phone, first);
    await sendPhoto(fixture.server, phone, second);
    await sendPhoto(fixture.server, phone, third);
    fixture.intercept = (request) =>
      new URL(request.url).pathname === `/v1/photos/${second}/preview`
        ? new Response('bad gateway', { status: badGateway })
        : undefined;
    const output = await runOk('wait', '--settle', '0');
    expect(output.photos).toMatchObject([
      { id: first, preview: previewOf(first) },
      {
        id: second,
        preview: null,
        error: { tag: 'UnexpectedResponse' },
      },
      { id: third, preview: previewOf(third) },
    ]);
    expect(output.photos[1].error.message).toContain('HTTP 502');

    fixture.intercept = () => undefined;
    const again = await runOk('wait', '--settle', '0');
    expect(again.photos).toMatchObject([
      { id: second, preview: previewOf(second) },
    ]);
  });

  it('includes a note the user adds while it listens for more photos', async () => {
    const waiting = runOk('wait', '--settle', '1');
    await Bun.sleep(100);
    await sendPhoto(fixture.server, phone, first);
    await Bun.sleep(300);
    expect(await addNote(first, 'what is this part?')).toBe(200);
    const output = await waiting;
    expect(output.photos).toMatchObject([
      { id: first, note: 'what is this part?', preview: previewOf(first) },
    ]);
  });

  it('includes a note the user adds while another preview downloads', async () => {
    await sendPhoto(fixture.server, phone, first);
    await sendPhoto(fixture.server, phone, second);
    let previewRequested: () => void = () => undefined;
    const slowPreview = new Promise<void>((resolve) => {
      previewRequested = resolve;
    });
    fixture.intercept = async (request) => {
      if (new URL(request.url).pathname !== `/v1/photos/${second}/preview`) {
        return;
      }
      previewRequested();
      await Bun.sleep(300);
      return fixture.server.fetch(request);
    };
    const waiting = runOk('wait', '--settle', '0');
    await slowPreview;
    await Bun.sleep(50);
    expect(await addNote(first, 'and this one?')).toBe(200);
    const output = await waiting;
    expect(output.photos).toMatchObject([
      { id: first, note: 'and this one?', preview: previewOf(first) },
      { id: second, preview: previewOf(second) },
    ]);
  });
});
