/** Kiểu dữ liệu trả về từ /api/v1/admin/* (xem server/src/services/admin.service.js). */

export type Page<T> = { items: T[]; hasMore: boolean; nextCursor: string | null };
export type Person = { uid: string; email: string | null; displayName: string | null } | null;

export type AdminMe = { uid: string; email: string; displayName: string | null; timezone: string };

export type DayPoint = {
  date: string;
  newUsers: number;
  activeUsers: number;
  notesCreated: number;
  postsCreated: number;
  aiCalls: number;
  aiErrors: number;
};

export type Overview = {
  days: number;
  timezone: string;
  generatedAt: number;
  kpis: {
    totalUsers: number;
    newUsers: number;
    lockedUsers: number;
    adminUsers: number;
    activeUsers: number;
    activeDevices: number;
    totalNotes: number;
    trashedNotes: number;
    totalSpaces: number;
    activeSpaces: number;
    totalPosts: number;
    photoBytes: number;
    photoCount: number;
    aiCalls: number;
    aiErrors: number;
    aiErrorRate: number;
    pendingReports: number;
  };
  series: DayPoint[];
};

export type UserRow = {
  uid: string;
  email: string | null;
  displayName: string | null;
  photoUrl: string | null;
  provider: string;
  role: 'user' | 'admin';
  isLocked: boolean;
  lockedReason: string | null;
  lockedAt: number | null;
  createdAt: number;
  lastLoginAt: number | null;
};

export type UserListItem = UserRow & {
  usage: { notes: number; spaces: number; photoBytes: number; aiCalls30d: number; activeDevices: number };
};

export type UserDetail = UserRow & {
  usage: {
    activeNotes: number;
    trashedNotes: number;
    folders: number;
    sharesGiven: number;
    sharesReceived: number;
    spacesOwned: number;
    spacesJoined: number;
    posts: number;
    comments: number;
    photos: number;
    photoBytes: number;
    aiCallsTotal: number;
    aiCalls30d: number;
    lastAiAt: number | null;
    reportsFiled: number;
  };
  aiByAction30d: { action: string; calls: number; errors: number }[];
  sessions: { id: string; deviceName: string | null; lastActiveAt: number; expiresAt: number }[];
  revokedSessions?: number;
};

export type SpaceRow = {
  id: string;
  name: string;
  description: string;
  joinCode: string;
  owner: Person;
  isArchived: boolean;
  isLocked: boolean;
  lockedReason: string | null;
  memberCount: number;
  sessionCount: number;
  postCount: number;
  pendingReports: number;
  lastActivityAt: number | null;
  createdAt: number;
  updatedAt: number;
};

export type SpaceDetail = SpaceRow & {
  members: {
    uid: string;
    email: string | null;
    displayName: string | null;
    role: 'host' | 'member';
    isLocked: boolean;
    joinedAt: number;
  }[];
  sessions: {
    id: string;
    title: string;
    posts: number;
    removedPosts: number;
    masterUpdatedAt: number | null;
    createdAt: number;
  }[];
  reports: Partial<Record<ReportStatus, number>>;
};

export type ReportStatus = 'pending' | 'resolved' | 'dismissed';
export type ReportAction = 'none' | 'remove_content' | 'lock_space';
export type TargetType = 'space' | 'post' | 'comment';

export type Report = {
  id: string;
  status: ReportStatus;
  reason: string;
  action: ReportAction | null;
  resolutionNote: string | null;
  createdAt: number;
  resolvedAt: number | null;
  reporter: Person;
  resolvedBy: Person;
  space: { id: string; name: string | null; isLocked: boolean | null } | null;
  pendingSameTarget: number;
  target: {
    type: TargetType;
    id: string;
    exists: boolean;
    title: string | null;
    content: string;
    removed: boolean | null;
    author: Person;
    photos: string[];
  };
};

export type StorageSummary = {
  databaseBytes: number;
  tables: { name: string; bytes: number; approxRows: number }[];
  photos: { count: number; bytes: number; maxBytes: number; avgBytes: number };
  topUsers: { uid: string; email: string | null; displayName: string | null; photos: number; bytes: number }[];
  notes: { active: number; trashed: number; expiredTrash: number; tombstones: number; trashDays: number };
};

export type CleanupResult = {
  dryRun: boolean;
  olderThanDays: number;
  photos: number;
  bytes: number;
  sample?: { ownerUid: string; ownerEmail: string | null; name: string; bytes: number; createdAt: number }[];
};

export type AiAction = 'chat' | 'summarize' | 'explain' | 'check' | 'agent_run';

export type AiUsage = {
  from: string;
  to: string;
  timezone: string;
  totals: {
    calls: number;
    errors: number;
    avg_latency: number;
    p95_latency: number;
    users: number;
    errorRate: number;
  };
  byAction: { action: AiAction; calls: number; errors: number; avg_latency: number }[];
  byStatus: { statusCode: number; errorCode: string | null; calls: number }[];
  series: { date: string; calls: number; errors: number }[];
  topTools: { tool: string; calls: number; failures: number; avg_ms: number }[];
  topUsers: { uid: string; email: string | null; displayName: string | null; calls: number; errors: number }[];
  skills: { slug: string; calls: number }[];
  models: { model: string; calls: number }[];
};

export type QuotaStatus = {
  gemini: {
    mock: boolean;
    model: string;
    fallback: string | null;
    keys: number;
    keysRejected: number;
    usingBackup: boolean;
    hasBackupKey: boolean;
    buckets: {
      model: string;
      rpm: number;
      usedLastMinute: number;
      keysPaused: number;
      pausedUntil: number | null;
    }[];
  };
  reachable: boolean | null;
  lastHour: { calls: number; quota_429: number; timeout_504: number; errors: number; avg_latency: number };
  checkedAt: number;
};

export type Skill = {
  id: string;
  slug: string;
  title: string;
  description: string;
  promptTemplate: string;
  isActive: boolean;
  uses30d: number;
  createdAt: number;
  updatedAt: number;
};

export type AuditEntry = {
  id: string;
  admin: Person;
  action: string;
  targetType: string;
  targetId: string | null;
  detail: Record<string, unknown>;
  createdAt: number;
};
