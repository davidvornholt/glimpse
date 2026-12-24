import { afterEach, beforeEach, expect, it } from 'bun:test';
import process from 'node:process';
import { failWhenIdle, ServerWentSilent } from './idle-body.ts';

const idleSeconds = 0.05;
const encoder = new TextEncoder();

let unhandled: Array<unknown> = [];
const recordUnhandled = (reason: unknown) => {
  unhandled.push(reason);
};
beforeEach(() => {
  unhandled = [];
  process.on('unhandledRejection', recordUnhandled);
});
afterEach(() => {
  process.off('unhandledRejection', recordUnhandled);
});

it('does not count the time the reader spends between parts', async () => {
  // The server sends the second part 90 ms after the first, longer than the
  // limit, but the reader asks for it only after 100 ms of its own work.
  let sent = 0;
  const source = new ReadableStream<Uint8Array>({
    pull: async (controller) => {
      if (sent > 0) {
        await Bun.sleep(90);
      }
      sent += 1;
      controller.enqueue(encoder.encode(`part ${sent}`));
      if (sent === 2) {
        controller.close();
      }
    },
  });
  const reader = failWhenIdle(
    new Response(source),
    idleSeconds,
  ).body?.getReader();
  expect((await reader?.read())?.done).toBe(false);
  await Bun.sleep(100);
  expect((await reader?.read())?.done).toBe(false);
  expect((await reader?.read())?.done).toBe(true);
});

it('fails once the server sends nothing while the reader waits', async () => {
  const source = new ReadableStream<Uint8Array>({
    pull: () => new Promise(() => undefined),
  });
  const reader = failWhenIdle(
    new Response(source),
    idleSeconds,
  ).body?.getReader();
  await expect(reader?.read()).rejects.toBeInstanceOf(ServerWentSilent);
});

it('closes the connection when the reader gives up during a read', async () => {
  let cancelled = false;
  const source = new ReadableStream<Uint8Array>({
    pull: () => new Promise(() => undefined),
    cancel: () => {
      cancelled = true;
    },
  });
  const reader = failWhenIdle(
    new Response(source),
    idleSeconds,
  ).body?.getReader();
  const pending = reader?.read();
  await Bun.sleep(10);
  await reader?.cancel();
  expect((await pending)?.done).toBe(true);
  await Bun.sleep(100);
  expect(cancelled).toBe(true);
  expect(unhandled).toEqual([]);
});
