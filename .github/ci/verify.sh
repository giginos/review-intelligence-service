#!/bin/sh
set -eu

if [ -f ops/compose.sh ]; then
    exec sh ops/compose.sh integration-test
fi

image=$(docker build --quiet --file - . <<'DOCKERFILE'
FROM maven:3.10.3-amazoncorretto-25-debian-trixie@sha256:f5941714d309533a67bcaf90b391187003c9f5666cbb87440cb7c13c29212785
WORKDIR /workspace
COPY .mvn/ .mvn/
COPY pom.xml ./
COPY src/ src/
CMD ["mvn", "-B", "-ntp", "clean", "verify"]
DOCKERFILE
)
exec docker run --rm "$image"
