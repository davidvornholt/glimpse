import process from 'node:process';
import { Effect } from 'effect';
import { CliError } from 'effect/cli';

// stdout carries the server's data as JSON; stderr carries errors as JSON.
// Pretty-print for people at a terminal; keep piped output compact for agents.
export const writeJson = (stream: NodeJS.WriteStream, value: unknown): void => {
  stream.write(
    `${JSON.stringify(value, null, stream.isTTY === true ? 2 : undefined)}\n`,
  );
};

export const emit = (value: unknown): Effect.Effect<void> =>
  Effect.sync(() => writeJson(process.stdout, value));

export const failureExitCode = 1;
export const usageExitCode = 2;

export type ReportedError = {
  readonly _tag: string;
  readonly message: string;
};

/**
 * What a failure is reported as. The server's refusals carry the server's
 * own tag, such as NotFound, so they read the same as in the API.
 */
export const reported = (error: unknown): ReportedError => {
  if (CliError.isCliError(error)) {
    return { _tag: 'UsageError', message: error.message };
  }
  const failure = error as ReportedError & { readonly tag?: string };
  return failure._tag === 'ServerRejected' && failure.tag !== undefined
    ? { _tag: failure.tag, message: failure.message }
    : failure;
};

// Errors about the arguments themselves, as opposed to the server's state or the
// connection. The server's InvalidRequest means the same: a note too long or
// a cursor it never gave out.
const invalidInputTags = new Set([
  'InvalidInput',
  'UsageError',
  'InvalidRequest',
]);

export const report = (error: ReportedError): Effect.Effect<void> =>
  Effect.sync(() => {
    writeJson(process.stderr, {
      error: { tag: error._tag, message: error.message },
    });
    process.exitCode = invalidInputTags.has(error._tag)
      ? usageExitCode
      : failureExitCode;
  });
