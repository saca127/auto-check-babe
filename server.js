const fs = require('fs');
const path = require('path');

const candidates = [
  path.join(__dirname, 'server', 'dist', 'src', 'server.js'),
  path.join(__dirname, 'dist', 'src', 'server.js'),
  path.join(__dirname, 'server', 'dist', 'server.js'),
  path.join(__dirname, 'dist', 'server.js'),
];

const target = candidates.find((p) => fs.existsSync(p));

if (!target) {
  console.error('[BabyMonitor] ❌ Error: Compiled server entrypoint not found.');
  console.error('Checked paths:', candidates);
  process.exit(1);
}

console.log(`[BabyMonitor] ✅ Launching server from: ${target}`);
require(target);
