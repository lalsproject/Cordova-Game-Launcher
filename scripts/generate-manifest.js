/**
 * Scan www/games/*, cari index.html (case-insensitive) di tiap folder game,
 * lalu tulis www/js/games.json yang dipakai launcher (www/js/app.js).
 *
 * Jalankan manual:  node scripts/generate-manifest.js
 * Otomatis dijalankan juga oleh workflow GitHub Actions setelah game
 * diekstrak dari game_asset.zip.
 */
const fs = require('fs');
const path = require('path');

const ROOT = path.join(__dirname, '..');
const GAMES_DIR = path.join(ROOT, 'www', 'games');
const OUT_FILE = path.join(ROOT, 'www', 'js', 'games.json');

const PALETTE = [
  '#FF6B6B', '#4ECDC4', '#FFD93D', '#6C5CE7', '#00B894',
  '#FD79A8', '#0984E3', '#E17055', '#00CEC9', '#A29BFE',
  '#FAB1A0', '#55EFC4'
];

function titleCase(str) {
  return str
    .replace(/[-_]+/g, ' ')
    .replace(/\s+/g, ' ')
    .trim()
    .replace(/\b\w/g, (c) => c.toUpperCase());
}

function findCaseInsensitive(dir, targetName) {
  const entries = fs.readdirSync(dir);
  return entries.find((e) => e.toLowerCase() === targetName.toLowerCase());
}

function findIconFile(dir) {
  const entries = fs.readdirSync(dir);
  return entries.find((e) => /^icon\.(png|jpg|jpeg|webp)$/i.test(e));
}

function main() {
  let games = [];

  if (fs.existsSync(GAMES_DIR)) {
    const folders = fs
      .readdirSync(GAMES_DIR)
      .filter((f) => {
        const full = path.join(GAMES_DIR, f);
        return fs.statSync(full).isDirectory() && !f.startsWith('.');
      })
      .sort((a, b) => a.localeCompare(b));

    folders.forEach((folder, i) => {
      const full = path.join(GAMES_DIR, folder);
      const indexFile = findCaseInsensitive(full, 'index.html');
      if (!indexFile) {
        console.warn(`[skip] "${folder}" tidak punya index.html, dilewati.`);
        return;
      }
      const iconFile = findIconFile(full);
      games.push({
        id: folder,
        title: titleCase(folder),
        path: `games/${folder}/${indexFile}`,
        icon: iconFile ? `games/${folder}/${iconFile}` : null,
        color: PALETTE[i % PALETTE.length]
      });
    });
  } else {
    console.warn(`Folder ${GAMES_DIR} belum ada.`);
  }

  fs.mkdirSync(path.dirname(OUT_FILE), { recursive: true });
  fs.writeFileSync(OUT_FILE, JSON.stringify(games, null, 2));
  console.log(`✔ games.json dibuat dengan ${games.length} game -> ${OUT_FILE}`);
}

main();
