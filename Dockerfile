FROM node:20-alpine

WORKDIR /app

# Copy all server files
COPY server/ ./

# Install dependencies (ignoring lifecycle scripts to prevent race conditions)
RUN npm install --ignore-scripts

# Build TypeScript
RUN npm run build

ENV NODE_ENV=production
ENV PORT=10000

EXPOSE 10000

CMD ["node", "server.js"]
