// TẠM THỜI: Firestore cho /api/* cũ. Xóa ở Chặng 5.
const { initializeApp, getApps } = require('firebase-admin/app');
const { getAuth } = require('firebase-admin/auth');
const { getFirestore } = require('firebase-admin/firestore');

function createLegacyFirestore(projectId) {
  if (!projectId || process.env.FIREBASE_AUTH_EMULATOR_HOST) {
    throw new Error('Cần Firebase project ID thật và phải tắt Auth Emulator.');
  }
  const appName = `notecraft-legacy-${projectId}`;
  const app = getApps().find((a) => a.name === appName) || initializeApp({ projectId }, appName);
  const auth = getAuth(app);
  let credentialsReady;
  function ready() {
    if (process.env.FIRESTORE_EMULATOR_HOST) return;
    credentialsReady ??= app.options.credential
      .getAccessToken()
      .then(() => true)
      .catch((error) => {
        credentialsReady = undefined;
        throw error;
      });
    return credentialsReady;
  }
  return { verify: (token) => auth.verifyIdToken(token), db: getFirestore(app), ready };
}

module.exports = { createLegacyFirestore };
