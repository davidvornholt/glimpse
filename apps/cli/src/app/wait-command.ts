import type { Photo } from '@glimpse/api/photo';
import { Effect, Option, Result } from 'effect';
import { Command } from 'effect/cli';
import { savePreview } from '../features/photos/files.ts';
import { getPhoto, photoJson } from '../features/photos/photos.ts';
import { waitForPhotos } from '../features/photos/waiting.ts';
import { bounded, optionalInt, optionalString } from './command-inputs.ts';
import { reported } from './output.ts';
import { timeHelp } from './photo-commands.ts';
import { runGlimpse } from './root.ts';
import { parseTime } from './time-inputs.ts';

// Long enough for the user to pick up the phone and take the photo, and short
// enough to finish inside the two minutes an agent's shell command may take.
const defaultTimeout = 100;
const maxTimeout = 600;
const defaultSettle = 5;
const maxSettle = 30;
const defaultSince = '5m';
const previewConcurrency = 4;

/**
 * A photo the wait returned, with the path of its preview, or with `error`
 * when the preview could not be saved, so one failed preview doesn't hide the
 * photos whose previews were saved and therefore count as viewed. The record
 * is read again afterwards, because the user often adds the note, and the
 * phone the original, while the wait listens for more photos.
 */
const withPreview = (photo: Photo) =>
  Effect.gen(function* () {
    const preview = yield* savePreview(photo.id).pipe(Effect.result);
    const latest = yield* getPhoto(photo.id).pipe(
      Effect.orElseSucceed(() => photo),
    );
    return Result.match(preview, {
      onSuccess: (path) => ({ ...photoJson(latest), preview: path }),
      onFailure: (failure) => {
        const { _tag, message } = reported(failure);
        return {
          ...photoJson(latest),
          preview: null,
          error: { tag: _tag, message },
        };
      },
    });
  });

export const wait = Command.make(
  'wait',
  {
    since: optionalString(
      'since',
      `Also return photos nobody looked at that arrived after this: ${timeHelp}. Defaults to ${defaultSince}, so a photo taken just before the wait counts.`,
    ),
    timeout: optionalInt(
      'timeout',
      `How many seconds to wait, from 0 to ${maxTimeout}. Defaults to ${defaultTimeout}.`,
    ),
    settle: optionalInt(
      'settle',
      `After a photo arrives, how many seconds to listen for more, such as the next page of a scan, from 0 to ${maxSettle}. Defaults to ${defaultSettle}.`,
    ),
  },
  ({ since, timeout, settle }) =>
    runGlimpse(
      Effect.all({
        after: parseTime(
          'since',
          Option.getOrElse(since, () => defaultSince),
          'start',
        ),
        timeoutSeconds: bounded('timeout', timeout, {
          fallback: defaultTimeout,
          min: 0,
          max: maxTimeout,
        }),
        settleSeconds: bounded('settle', settle, {
          fallback: defaultSettle,
          min: 0,
          max: maxSettle,
        }),
      }),
      (options) =>
        Effect.gen(function* () {
          const photos = yield* waitForPhotos(options);
          if (photos.length === 0) {
            return {
              photos: [],
              timedOut: true,
              next: `No photo arrived in ${options.timeoutSeconds} s. To keep waiting without missing one, run: glimpse wait --since ${options.after}`,
            };
          }
          const withPreviews = yield* Effect.forEach(photos, withPreview, {
            concurrency: previewConcurrency,
          });
          return { photos: withPreviews, timedOut: false };
        }),
    ),
).pipe(
  Command.withDescription(
    'Wait until the phone sends a photo nobody has looked at yet, then save its preview and print it with the path, as `preview` does, or with `error` if the preview could not be saved. While it waits, the Glimpse app shows that an agent is waiting.',
  ),
);
