const millisPerSecond = 1000;

/** The server sent nothing more of a response's body for too long. */
export class ServerWentSilent extends Error {}

/**
 * The same response, with a body that fails with `ServerWentSilent` and
 * closes the connection once the server sends nothing for `idleSeconds` while
 * the body is being read. Only the time spent waiting for the server counts,
 * so a large download that keeps arriving is never cut off, and neither is a
 * slow reader, such as one writing each part to disk.
 */
export const failWhenIdle = (
  response: Response,
  idleSeconds: number,
): Response => {
  const { body } = response;
  if (body === null) {
    return response;
  }
  const reader = body.getReader();
  let timer: ReturnType<typeof setTimeout> | undefined;
  const idleBody = new ReadableStream<Uint8Array>({
    pull: (controller) =>
      new Promise<void>((resolve) => {
        // Whichever comes first, the next part or the time limit, settles
        // this read; the other one then finds it settled and does nothing.
        let settled = false;
        const settle = (finish: () => void) => {
          if (!settled) {
            settled = true;
            clearTimeout(timer);
            finish();
            resolve();
          }
        };
        timer = setTimeout(
          () =>
            settle(() => {
              controller.error(
                new ServerWentSilent(`it sent nothing for ${idleSeconds} s`),
              );
              reader.cancel().catch(() => undefined);
            }),
          idleSeconds * millisPerSecond,
        );
        reader.read().then(
          (part) =>
            settle(() => {
              if (part.done) {
                controller.close();
              } else {
                controller.enqueue(part.value);
              }
            }),
          (error: unknown) => settle(() => controller.error(error)),
        );
      }),
    cancel: (reason) => {
      clearTimeout(timer);
      return reader.cancel(reason);
    },
  });
  return new Response(idleBody, {
    status: response.status,
    statusText: response.statusText,
    headers: response.headers,
  });
};
