// Offline exporter. Pass the path to three@0.167.1/build/three.module.js.
// The checked-in meshes can be placed by the Python baker without Node.
import { mkdtemp, readFile, writeFile, rm } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join, resolve, dirname } from 'node:path';
import { pathToFileURL, fileURLToPath } from 'node:url';
import { gzipSync } from 'node:zlib';

const root = dirname(fileURLToPath(import.meta.url));
if (!process.argv[2]) throw new Error('Provide the three.module.js path from three@0.167.1');
const temp = await mkdtemp(join(tmpdir(), 'pearl-eztree-'));
try {
  await writeFile(join(temp, 'three.mjs'), await readFile(resolve(process.argv[2])));
  // The upstream modules are distributed for bundlers. Resolve bare imports
  // for Node while keeping the downloaded files byte-for-byte intact.
  for (const name of ['rng', 'enums', 'branch', 'options', 'trellis', 'tree']) {
    const source = await readFile(join(root, 'ez-tree', name + '.js'), 'utf8');
    const resolved = source.replaceAll("from 'three'", "from './three.mjs'")
      .replace(/from '(\.\/[a-z]+)'/g, "from '$1.mjs'")
      .replace("import { loadPreset } from './presets/index';",
        'const loadPreset = () => { throw new Error("Use the supplied JSON preset"); };');
    await writeFile(join(temp, name + '.mjs'), resolved);
  }
  const { Tree } = await import(pathToFileURL(join(temp, 'tree.mjs')).href);
  const output = {};
  for (const species of ['ash', 'aspen']) {
    const preset = JSON.parse(await readFile(join(root, 'ez-tree', 'presets', species + '_medium.json')));
    const tree = new Tree();
    tree.options.copy(preset);
    // Each original leaf texture is a transparent photographed sprig. Thin
    // the cards and enlarge the retained sprigs to preserve their coverage.
    for (const detail of ['near', 'middle']) {
      const near = detail === 'near';
      if (!near) {
        // At this distance the thinnest twig is subpixel. Keep its original
        // leaf anchors, and keep the thicker limbs supporting the canopy.
        tree.skeleton.branches = tree.skeleton.branches.filter(b => b.baseRadius > 0.27);
      }
      const geometry = tree.createGeometry({
        sectionStride: near ? (species === 'ash' ? 4 : 3) : 6,
        segmentFactor: near ? 0.52 : 0.36,
        leafStride: species === 'ash' ? (near ? 5 : 12) : (near ? 2 : 5),
        leafScale: species === 'ash' ? (near ? 2.35 : 3.22) : (near ? 1.95 : 2.65),
        billboard: 'single',
      });
      const model = {};
      for (const [name, geom] of Object.entries(geometry)) {
        const values = key => Array.from(geom.getAttribute(key).array, v => Math.round(v * 10000) / 10000);
        model[name] = { position: values('position'), normal: values('normal'), uv: values('uv'),
          index: Array.from(geom.index.array) };
        console.log(species, detail, name, geom.index.count / 3, 'triangles');
      }
      output[species + '_' + detail] = model;
    }
  }
  await writeFile(join(root, 'models.json.gz'), gzipSync(JSON.stringify(output), { level: 9 }));
} finally {
  await rm(temp, { recursive: true, force: true });
}
