import { describe, expect, it } from 'bun:test';
import { Effect, Layer, Schema } from 'effect';
import { FetchHttpClient } from 'effect/http';
import {
  Glimpse,
  type GlimpseRequest,
  makeGlimpse,
  requestJson,
  SilenceSeconds,
} from './glimpse.ts';

const server = 'https://glimpse.example.com';
const silenceSeconds = 0.1;
const encoder = new TextEncoder();

/** A fetch that never answers, the way one to a lost server hangs. */
const neverAnswers = ((_input: RequestInfo | URL, init?: RequestInit) =>
  new Promise<Response>((_resolve, reject) => {
    init?.signal?.addEventListener('abort', () => reject(init.signal?.reason));
  })) as typeof globalThis.fetch;

/** A fetch that answers after `millis`, with the JSON body `{ "ok": true }`. */
const answersAfter = (millis: number) =>
  (async () => {
    await Bun.sleep(millis);
    return Response.json({ ok: true });
  }) as unknown as typeof globalThis.fetch;

/**
 * A fetch that answers at once with `status` and sends the parts of its body
 * with `gapMillis` between them, then stops sending and keeps the connection
 * open when `stall`.
 */
const sendsParts = (
  parts: ReadonlyArray<string>,
  gapMillis: number,
  stall: boolean,
  status = 200,
) =>
  (() => {
    let next = 0;
    const body = new ReadableStream<Uint8Array>({
      pull: async (controller) => {
        if (next > 0) {
          await Bun.sleep(gapMillis);
        }
        const part = parts[next];
        next += 1;
        if (part !== undefined) {
          controller.enqueue(encoder.encode(part));
        } else if (stall) {
          await new Promise(() => undefined);
        } else {
          controller.close();
        }
      },
    });
    return Promise.resolve(
      new Response(body, {
        status,
        headers: { 'content-type': 'application/json' },
      }),
    );
  }) as unknown as typeof globalThis.fetch;

const Ok = Schema.Struct({ ok: Schema.Boolean });

const requestOk = (fetch: typeof globalThis.fetch, request: GlimpseRequest) =>
  requestJson(request, Ok).pipe(
    Effect.provide(
      Layer.effect(Glimpse, makeGlimpse({ server, token: 'token' })).pipe(
        Layer.provide(FetchHttpClient.layer),
      ),
    ),
    Effect.provideService(FetchHttpClient.Fetch, fetch),
    Effect.provideService(SilenceSeconds, silenceSeconds),
    Effect.result,
    Effect.runPromise,
  );

const photos: GlimpseRequest = { method: 'GET', path: '/v1/photos' };

const unreachable = (reason: string) => ({
  _tag: 'Failure',
  failure: {
    _tag: 'ServerUnreachable',
    message: `Could not reach ${server}: ${reason}.`,
  },
});

describe('a request to a server that goes silent', () => {
  it('fails as unreachable when the server never answers', async () => {
    expect(await requestOk(neverAnswers, photos)).toMatchObject(
      unreachable(`it did not answer within ${silenceSeconds} s`),
    );
  });

  it('waits for a long poll as long as the server may hold it', async () => {
    const result = await requestOk(answersAfter(200), {
      ...photos,
      holdSeconds: 0.3,
    });
    expect(result).toMatchObject({ _tag: 'Success', success: { ok: true } });
  });

  it('fails as unreachable when the body stops arriving', async () => {
    expect(
      await requestOk(sendsParts(['{"ok":'], 0, true), photos),
    ).toMatchObject(unreachable(`it sent nothing for ${silenceSeconds} s`));
  });

  it('fails as unreachable when an error answer stops arriving', async () => {
    const unavailable = 503;
    expect(
      await requestOk(sendsParts(['{"error":'], 0, true, unavailable), photos),
    ).toMatchObject(unreachable(`it sent nothing for ${silenceSeconds} s`));
  });

  it('keeps reading a body that arrives slowly but steadily', async () => {
    const parts = ['{', '"ok"', ':', 'true', '}'];
    const result = await requestOk(sendsParts(parts, 60, false), photos);
    expect(result).toMatchObject({ _tag: 'Success', success: { ok: true } });
  });
});
