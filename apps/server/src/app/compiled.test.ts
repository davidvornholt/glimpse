import { afterAll, beforeAll, expect, it } from 'bun:test';
import { mkdtemp, rm } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';

let folder: string;

beforeAll(async () => {
  folder = await mkdtemp(join(tmpdir(), 'glimpse-server-compiled-'));
  await Promise.all([
    Bun.write(join(folder, 'bunfig.toml'), 'preload = ["./preload.ts"]\n'),
    Bun.write(join(folder, 'preload.ts'), 'console.log("preloaded");\n'),
    Bun.write(join(folder, '.env'), `GLIMPSE_DATA_DIR=${folder}\n`),
  ]);
});

afterAll(() => rm(folder, { recursive: true }));

it('runs no code and takes no settings from the folder it starts in', async () => {
  const binary = join(folder, 'glimpse-server');
  await Bun.$`bun run build --outfile ${binary}`
    .cwd(join(import.meta.dir, '../..'))
    .quiet();
  const { stdout, stderr } = await Bun.$`env -i HOME=${folder} ${binary}`
    .cwd(folder)
    .nothrow()
    .quiet();
  const output = `${stdout}${stderr}`;
  expect(output).not.toContain('preloaded');
  // It stops at the first setting that is missing.
  expect(output).toContain('GLIMPSE_DATA_DIR');
});
