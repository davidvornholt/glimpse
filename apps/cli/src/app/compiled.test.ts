import { afterAll, beforeAll, expect, it } from 'bun:test';
import { mkdtemp, rm } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';

// Agents run glimpse inside repositories that other people wrote.
let folder: string;

beforeAll(async () => {
  folder = await mkdtemp(join(tmpdir(), 'glimpse-compiled-'));
  await Promise.all([
    Bun.write(join(folder, 'bunfig.toml'), 'preload = ["./preload.ts"]\n'),
    Bun.write(join(folder, 'preload.ts'), 'console.log("preloaded");\n'),
    Bun.write(
      join(folder, '.env'),
      `XDG_CONFIG_HOME=${join(folder, 'config')}\n`,
    ),
    Bun.write(
      join(folder, 'config/glimpse/credentials.json'),
      JSON.stringify({
        server: 'https://glimpse.example.com',
        token: 'a'.repeat(64),
      }),
    ),
  ]);
});

afterAll(() => rm(folder, { recursive: true }));

it('runs no code and takes no settings from the folder it starts in', async () => {
  const binary = join(folder, 'glimpse');
  await Bun.$`bun run build --outfile ${binary}`
    .cwd(join(import.meta.dir, '../..'))
    .quiet();
  const { stdout } = await Bun.$`env -i HOME=${folder} ${binary} status`
    .cwd(folder)
    .nothrow()
    .quiet();
  expect(JSON.parse(stdout.toString())).toMatchObject({ signedIn: false });
});
