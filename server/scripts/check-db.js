const { randomUUID } = require('node:crypto');
const { configuredFirebase } = require('../src/index');

async function check() {
  const { db, ready } = configuredFirebase();
  if (!db) throw Error('project');
  try {
    // Verify access without reading any existing notes or writing test data.
    await ready();
    await db.collection('users').doc(randomUUID()).get();
    console.log(
      'OK: Node.js đọc được Firestore (' +
        (process.env.FIRESTORE_EMULATOR_HOST ? 'emulator' : 'cloud') +
        ').',
    );
  } finally {
    await db.terminate();
  }
}

check().catch((err) => {
  console.error(
    err.message === 'project'
      ? 'Thiếu FIREBASE_PROJECT_ID.'
      : 'Chưa đọc được Firestore. Kiểm tra GOOGLE_APPLICATION_CREDENTIALS, project và quyền IAM.',
  );
  process.exitCode = 1;
});
