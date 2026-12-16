const fs = require('node:fs');
const path = require('node:path');
const { initializeApp, getApps, cert } = require('firebase-admin/app');
const { getAuth } = require('firebase-admin/auth');

function readDefaultProjectId() {
  const googleServicesPath = path.resolve(__dirname, '../../../app/google-services.json');
  if (!fs.existsSync(googleServicesPath)) return null;
  try {
    const json = JSON.parse(fs.readFileSync(googleServicesPath, 'utf8'));
    return json?.project_info?.project_id || null;
  } catch {
    return null;
  }
}

function loadServiceAccount({ serviceAccountJson, serviceAccountPath }) {
  if (serviceAccountJson) {
    return JSON.parse(serviceAccountJson);
  }
  if (serviceAccountPath) {
    const resolved = path.resolve(process.cwd(), serviceAccountPath);
    return JSON.parse(fs.readFileSync(resolved, 'utf8'));
  }
  return null;
}

function createFirebaseAuth({
  projectId = process.env.FIREBASE_PROJECT_ID,
  serviceAccountJson = process.env.FIREBASE_SERVICE_ACCOUNT_JSON,
  serviceAccountPath = process.env.FIREBASE_SERVICE_ACCOUNT_PATH,
} = {}) {
  if (process.env.FIREBASE_AUTH_EMULATOR_HOST) {
    throw new Error('Cần Firebase project ID thật và phải tắt Auth Emulator.');
  }

  const serviceAccount = loadServiceAccount({ serviceAccountJson, serviceAccountPath });
  const resolvedProjectId = projectId || serviceAccount?.project_id || readDefaultProjectId();

  if (!resolvedProjectId) {
    throw new Error('Thiếu FIREBASE_PROJECT_ID (hoặc app/google-services.json).');
  }

  const hasAdminCredential = Boolean(serviceAccount || process.env.GOOGLE_APPLICATION_CREDENTIALS);
  const appName = `notecraft-${resolvedProjectId}-${hasAdminCredential ? 'admin' : 'public'}`;
  const existing = getApps().find((a) => a.name === appName);

  const app =
    existing ||
    initializeApp(
      serviceAccount
        ? { credential: cert(serviceAccount), projectId: resolvedProjectId }
        : { projectId: resolvedProjectId },
      appName,
    );

  const auth = getAuth(app);

  return {
    projectId: resolvedProjectId,
    canRevoke: hasAdminCredential,
    verify: (token, { checkRevoked = false } = {}) =>
      auth.verifyIdToken(token, Boolean(checkRevoked && hasAdminCredential)),
    revokeRefreshTokens: async (uid) => {
      if (!hasAdminCredential) return false;
      await auth.revokeRefreshTokens(uid);
      return true;
    },
  };
}

module.exports = { createFirebaseAuth, readDefaultProjectId };
