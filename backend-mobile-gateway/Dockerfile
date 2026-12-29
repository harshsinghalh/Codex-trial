# SPDX-License-Identifier: EPL-2.0
FROM rust:1.91.1-bookworm AS build
RUN apt-get update && apt-get install -y --no-install-recommends cmake pkg-config libssl-dev zlib1g-dev \
    && rm -rf /var/lib/apt/lists/*
WORKDIR /src
COPY Cargo.toml Cargo.lock ./
COPY core-rust/crates/huly-rpc/ core-rust/crates/huly-rpc/
COPY core-rust/crates/huly-crypto/ core-rust/crates/huly-crypto/
COPY backend-mobile-gateway/Cargo.toml backend-mobile-gateway/Cargo.lock backend-mobile-gateway/
COPY backend-mobile-gateway/src/ backend-mobile-gateway/src/
RUN cargo build --locked --release --manifest-path backend-mobile-gateway/Cargo.toml

FROM debian:bookworm-slim
RUN apt-get update && apt-get install -y --no-install-recommends ca-certificates curl libssl3 zlib1g \
    && rm -rf /var/lib/apt/lists/* \
    && install -d -o 10001 -g 10001 -m 0700 /var/lib/huly-mobile
COPY --from=build /src/backend-mobile-gateway/target/release/huly-mobile-gateway /usr/local/bin/huly-mobile-gateway
ENV GATEWAY_BIND=0.0.0.0:8877 GATEWAY_DATABASE=/var/lib/huly-mobile/registry.db
USER 10001:10001
EXPOSE 8877
HEALTHCHECK --interval=30s --timeout=4s --retries=3 CMD ["curl","-fsS","--noproxy","*","http://127.0.0.1:8877/healthz"]
ENTRYPOINT ["/usr/local/bin/huly-mobile-gateway"]
