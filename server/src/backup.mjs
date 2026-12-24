import { createConfig } from './config.mjs';
import { JsonDatabase } from './db.mjs';

const config = createConfig();
const db = new JsonDatabase(config.dataDir, config.backupDir);
db.init();
const result = db.createSnapshotBackup('cli');
console.log(`Backup created successfully at: ${result.path}`);
