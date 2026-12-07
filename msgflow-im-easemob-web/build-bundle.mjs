import {build} from 'esbuild';
import {fileURLToPath} from 'node:url';
import {resolve} from 'node:path';

const output=process.argv[2];
if(!output)throw new Error('An explicit output file is required');
await build({entryPoints:[fileURLToPath(new URL('./src/index.mjs',import.meta.url))],bundle:true,format:'esm',platform:'browser',outfile:resolve(output)});
