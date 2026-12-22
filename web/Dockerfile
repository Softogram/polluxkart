# The website as one image, for your own machine and for the servers.
# The name of the image below holds only the main version, so each build takes the newest repaired one.
# The same image runs on staging and in production: every difference is a setting read when it starts.

FROM node:26-slim AS build
# Next.js would send numbers about each build to its makers.
ENV NEXT_TELEMETRY_DISABLED=1
WORKDIR /web
COPY package.json ./
# The version of pnpm is pinned in package.json, and this reads it from there.
# hadolint ignore=DL3016
RUN npm install --global "$(node -p "require('./package.json').packageManager")"
COPY pnpm-lock.yaml pnpm-workspace.yaml ./
RUN pnpm install --frozen-lockfile
COPY . .
# Without any setting and without the API: nothing of staging or production is baked in.
RUN pnpm build
# The server with only the files that it needs, the files for browsers, and the start. Without the keys
# that next build made, because each start makes its own (keys.mjs).
RUN mkdir /image \
 && cp -a .next/standalone/. /image/ \
 && cp -a .next/static /image/.next/static \
 && cp keys.mjs /image/ \
 && node keys.mjs forget /image

FROM node:26-slim AS runtime
# The repairs of the system that its makers published after the base was made. make images builds this
# step anew for each release, so a known hole with a repair never waits for the next base.
RUN apt-get update -q && apt-get upgrade -qy && rm -rf /var/lib/apt/lists/*
WORKDIR /web
ENV NODE_ENV=production
ENV NEXT_TELEMETRY_DISABLED=1
# Otherwise the server listens only at the container's own name, and the health check asks 127.0.0.1.
ENV HOSTNAME=0.0.0.0
ENV PORT=3000
COPY --from=build /image ./
# Not the administrator, so a break-in stays small. The files belong to the administrator, so the
# website cannot change them. It writes only its keys, into /tmp.
USER 10001
EXPOSE 3000
# A page that does not need the API: restarting the website cannot repair the API.
HEALTHCHECK --interval=5s --timeout=6s --start-period=30s --retries=3 \
  CMD ["node", "-e", "fetch('http://127.0.0.1:3000/robots.txt').then((answer) => process.exit(answer.ok ? 0 : 1), () => process.exit(1))"]
CMD ["node", "keys.mjs", "start"]
