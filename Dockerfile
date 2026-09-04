# Multi-stage Dockerfile for Baby Monitor Signaling & Web Parent Server
FROM node:20-alpine AS builder

WORKDIR /app

# Copy server package manifests
COPY server/package*.json ./
RUN npm install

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
ENV PORT=10000

COPY server/package*.json ./
RUN npm install --omit=dev

COPY --from=builder /app/dist ./dist
COPY --from=builder /app/public ./public
COPY server/server.js ./server.js

EXPOSE 10000

CMD ["node", "server.js"]
