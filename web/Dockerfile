# The website as one image, for your own machine and for the servers.
# The name of the image below holds only the main version, so each build takes the newest repaired one.

FROM node:26-slim AS pnpm
WORKDIR /web
COPY package.json ./
RUN npm install --global "$(node -p "require('./package.json').packageManager")"
COPY pnpm-lock.yaml pnpm-workspace.yaml ./

FROM pnpm AS build
RUN --mount=type=cache,target=/pnpm-store pnpm install --frozen-lockfile --store-dir /pnpm-store
COPY . .
RUN pnpm build

FROM pnpm AS libraries
RUN --mount=type=cache,target=/pnpm-store pnpm install --frozen-lockfile --prod --store-dir /pnpm-store

FROM node:26-slim
WORKDIR /web
ENV NODE_ENV=production
COPY --from=libraries /web/node_modules ./node_modules
COPY package.json next.config.ts ./
COPY --from=build /web/.next ./.next
# Not the administrator, so a break-in stays small.
USER 10001
EXPOSE 3000
# A page that does not need the API: restarting the website cannot repair the API.
HEALTHCHECK --interval=5s --timeout=6s --start-period=30s --retries=3 \
  CMD ["node", "-e", "fetch('http://127.0.0.1:3000/robots.txt').then((answer) => process.exit(answer.ok ? 0 : 1), () => process.exit(1))"]
CMD ["node", "node_modules/next/dist/bin/next", "start"]
