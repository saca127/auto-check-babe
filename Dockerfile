# Multi-stage Dockerfile for Baby Monitor Signaling & Web Parent Server
FROM node:20-alpine AS builder

WORKDIR /app

# Copy server package manifests
COPY server/package*.json ./
RUN npm ci

# Copy server source and public assets
COPY server/tsconfig.json ./
COPY server/src ./src
COPY server/public ./public

# Build TypeScript
RUN npm run build

# Production image
FROM node:20-alpine AS runner

WORKDIR /app

ENV NODE_ENV=production
ENV PORT=8080
ENV HOST=0.0.0.0

COPY server/package*.json ./
RUN npm ci --only=production

COPY --from=builder /app/dist ./dist
COPY --from=builder /app/public ./public

EXPOSE 8080

CMD ["node", "dist/src/server.js"]
