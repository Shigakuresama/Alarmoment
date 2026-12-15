FROM node:26-bookworm-slim AS checked
WORKDIR /service
COPY *.mjs package.json ./
COPY test ./test
RUN node --test

FROM node:26-bookworm-slim
WORKDIR /service
COPY --from=checked /service/*.mjs /service/package.json ./
RUN mkdir /state && chown node:node /state
USER node
ENV BIND=0.0.0.0 PORT=8787 BRIDGE_DB=/state/bridge.sqlite
VOLUME /state
EXPOSE 8787
HEALTHCHECK --interval=30s --timeout=5s CMD node -e "fetch('http://127.0.0.1:8787/health').then(r=>process.exit(r.ok?0:1))"
CMD ["node","index.mjs"]
