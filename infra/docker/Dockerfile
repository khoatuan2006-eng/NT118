# syntax=docker/dockerfile:1.7
# Ảnh chạy NoteCraft server + Web Admin (đã build) trong một container.
# Build từ thư mục gốc repo:
#   docker build -f infra/docker/Dockerfile -t notecraft-api .
# File Dockerfile.dockerignore cạnh file này quyết định những gì được gửi vào build context.

ARG NODE_VERSION=22

# ---------- 1. Build Web Admin (Vite) ----------
FROM node:${NODE_VERSION}-alpine AS web
WORKDIR /src/web-admin
COPY web-admin/package.json web-admin/package-lock.json ./
RUN npm ci
COPY web-admin/ ./
# TODO(infra): Web Admin gọi API cùng origin (/api/v1) nên để trống VITE_API_BASE_URL.
# Chỉ đặt khi deploy Web Admin riêng (CDN) — khi đó nhớ thêm origin của CDN vào CORS_ORIGINS của server.
ARG VITE_API_BASE_URL=""
ENV VITE_API_BASE_URL=${VITE_API_BASE_URL}
RUN npm run build

# ---------- 2. Cài thư viện production cho server ----------
FROM node:${NODE_VERSION}-alpine AS deps
WORKDIR /app/server
COPY server/package.json server/package-lock.json ./
RUN npm ci --omit=dev && npm cache clean --force

# ---------- 3. Ảnh chạy ----------
FROM node:${NODE_VERSION}-alpine AS runtime
ENV NODE_ENV=production \
    TLS_MODE=http \
    HOST=0.0.0.0 \
    PORT=3000 \
    ADMIN_WEB_DIR=/app/web-admin/dist
WORKDIR /app/server
COPY --from=deps --chown=node:node /app/server/node_modules ./node_modules
COPY --chown=node:node server/package.json ./
COPY --chown=node:node server/src ./src
COPY --chown=node:node server/scripts ./scripts
COPY --chown=node:node server/migrations ./migrations
COPY --from=web --chown=node:node /src/web-admin/dist /app/web-admin/dist
USER node
EXPOSE 3000
HEALTHCHECK --interval=30s --timeout=5s --start-period=20s --retries=3 \
  CMD wget -qO- "http://127.0.0.1:${PORT}/health" >/dev/null || exit 1
# Biến môi trường (DATABASE_URL, JWT_SECRET, GEMINI_API_KEY…) truyền lúc chạy, không nằm trong ảnh.
CMD ["node", "src/index.js"]
