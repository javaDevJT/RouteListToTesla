# syntax=docker/dockerfile:1
ARG JAVA_BUILD_IMAGE=eclipse-temurin:25-jdk-noble@sha256:e1a6ad3d4280bd8c0e501c240b51c85534caf2322a2ae9156fc64ed263f3892f
ARG RUNTIME_IMAGE=ubuntu:26.04@sha256:d66b366dac61b575bee2aef07e9c26e8070096fbe84a3d4d3eb0da069b5d76db

FROM ${JAVA_BUILD_IMAGE} AS java-base

FROM java-base AS java-build
# Temurin's November CSPU binary is published ahead of its Docker images.
# Pin its official checksum and use the patched JDK for compilation and jlink.
ADD --checksum=sha256:760f91b22c3efc9bd1b64ff950598231be82928cc807e30691a0e7a2995a62c0 \
    https://github.com/adoptium/temurin25-binaries/releases/download/jdk-25.0.5.1%2B2/OpenJDK25U-jdk_x64_linux_hotspot_25.0.5.1_2.tar.gz /tmp/patched-jdk.tar.gz
RUN mkdir -p /opt/java/patched \
    && tar -xzf /tmp/patched-jdk.tar.gz --strip-components=1 -C /opt/java/patched \
    && rm /tmp/patched-jdk.tar.gz \
    && grep -F 'JAVA_VERSION="25.0.5.1"' /opt/java/patched/release
ENV JAVA_HOME=/opt/java/patched PATH="/opt/java/patched/bin:${PATH}"
WORKDIR /build
COPY --chmod=0755 mvnw ./
COPY .mvn/ .mvn/
COPY pom.xml ./
RUN --mount=type=cache,target=/root/.m2 ./mvnw -B -ntp dependency:go-offline
COPY src/ src/
RUN --mount=type=cache,target=/root/.m2 ./mvnw -B -ntp package

# jdeps covers static references; Spring/TLS/locale providers also use reflection.
RUN mkdir /build/extracted \
    && cd /build/extracted \
    && jar -xf /build/target/RouteListToTesla-*.jar \
    && jdeps --ignore-missing-deps --recursive --multi-release 25 \
        --print-module-deps --class-path 'BOOT-INF/lib/*' BOOT-INF/classes > /build/java-modules.txt \
    && jlink --add-modules "$(cat /build/java-modules.txt),jdk.crypto.ec,jdk.unsupported,jdk.charsets,jdk.localedata" \
        --strip-debug --no-header-files --no-man-pages --compress=zip-6 --output /build/jre

FROM ${RUNTIME_IMAGE} AS ubuntu-base
# The minimal Ubuntu base has no CA bundle. Bootstrap HTTPS using the pinned
# Temurin image, then let Ubuntu install its own ca-certificates package.
COPY --from=java-base /etc/ssl/certs/ca-certificates.crt /etc/ssl/certs/ca-certificates.crt
RUN sed -i 's|http://archive.ubuntu.com/ubuntu|https://archive.ubuntu.com/ubuntu|g; s|http://security.ubuntu.com/ubuntu|https://security.ubuntu.com/ubuntu|g' /etc/apt/sources.list.d/ubuntu.sources \
    && printf '%s\n' 'Acquire::Retries "3";' 'Acquire::https::Timeout "30";' \
         'Acquire::https::CAInfo "/etc/ssl/certs/ca-certificates.crt";' \
         'Acquire::https::Verify-Peer "true";' 'Acquire::https::Verify-Host "true";' \
         > /etc/apt/apt.conf.d/80route-downloads

FROM ubuntu-base AS runtime-base
# Rockcraft adds a Pebble binary to this base. Java runs directly;
# remove the unused service manager rather than ship its vulnerable Go runtime.
RUN rm -f /usr/bin/pebble \
    && apt-get --error-on=any update && apt-get upgrade -y \
    && apt-get install -y --no-install-recommends \
        ca-certificates curl findutils python3 tesseract-ocr tesseract-ocr-eng \
        libgomp1 libgl1 libglib2.0-0t64 libxcb1 libfreetype6 libfontconfig1 \
    && rm -rf /var/lib/apt/lists/*

# Keep native compilation independent of the runtime security-refresh stage.
FROM ubuntu-base AS opencv-build
RUN apt-get --error-on=any update && apt-get install -y --no-install-recommends \
    build-essential python3-dev python3-venv \
    && rm -rf /var/lib/apt/lists/*
COPY ocr/opencv-build-constraints.txt /tmp/opencv-build-constraints.txt
# Ubuntu's bundled pip predates --build-constraint.
RUN python3 -m venv /opt/opencv-build \
    && /opt/opencv-build/bin/pip install --no-cache-dir pip==26.2.2 \
    && CMAKE_ARGS="-DWITH_FFMPEG=OFF -DVIDEOIO_ENABLE_PLUGINS=OFF -DWITH_GSTREAMER=OFF -DWITH_V4L=OFF -DWITH_QT=OFF -DWITH_GTK=OFF -DWITH_OPENGL=OFF -DBUILD_EXAMPLES=OFF" \
         CMAKE_BUILD_PARALLEL_LEVEL=4 \
       /opt/opencv-build/bin/pip wheel --no-cache-dir --no-deps \
         --build-constraint /tmp/opencv-build-constraints.txt \
         --no-binary=opencv-python,opencv-python-headless \
         --wheel-dir=/opencv-wheelhouse \
         opencv-python==5.0.0.93 opencv-python-headless==5.0.0.93

FROM runtime-base AS ocr-build
RUN apt-get --error-on=any update && apt-get install -y --no-install-recommends python3-venv \
    && rm -rf /var/lib/apt/lists/*
COPY --from=opencv-build /opencv-wheelhouse /tmp/opencv-wheelhouse
COPY ocr/requirements.txt /app/ocr/requirements.txt
RUN --mount=type=cache,target=/root/.cache/pip python3 -m venv /opt/ocr \
    && /opt/ocr/bin/pip install --no-cache-dir --no-index --no-deps \
         --find-links=/tmp/opencv-wheelhouse \
         opencv-python==5.0.0.93 opencv-python-headless==5.0.0.93 \
    && rm -rf /tmp/opencv-wheelhouse \
    && /opt/ocr/bin/pip install -r /app/ocr/requirements.txt \
    && /opt/ocr/bin/pip check
COPY ocr/verify_opencv.py /app/ocr/verify_opencv.py
RUN /opt/ocr/bin/python /app/ocr/verify_opencv.py
COPY ocr/download_models.py ocr/models.json /app/ocr/
RUN /opt/ocr/bin/python /app/ocr/download_models.py --directory /app/ocr/models --manifest /app/ocr/models.json

FROM runtime-base AS runtime
RUN groupadd --gid 10001 router \
    && useradd --uid 10001 --gid router --no-create-home --shell /usr/sbin/nologin router \
    && mkdir -p /app/cache && chown 10001:10001 /app/cache
WORKDIR /app
COPY --from=java-build /build/jre /opt/java
COPY --from=java-build /build/java-modules.txt /app/java-modules.txt
COPY --from=java-build /build/target/*.jar /app/app.jar
COPY --from=ocr-build /opt/ocr /opt/ocr
COPY --from=ocr-build /app/ocr /app/ocr
COPY ocr/consensus.py /app/ocr/consensus.py
COPY --chmod=0755 ocr/run /app/ocr/run

# Validate installed packages in the assembled runtime, after all stage copies.
RUN set -eu; \
    test ! -e /usr/bin/pebble; \
    test ! -L /usr/bin/pebble; \
    for dependency in libssl3t64 openssl openssl-provider-legacy; do \
        installed_version="$(dpkg-query -W -f='${Version}' "$dependency")"; \
        printf '%s %s\n' "$dependency" "$installed_version"; \
        dpkg --compare-versions "$installed_version" ge 3.5.5-1ubuntu3.6; \
    done

ENV JAVA_HOME=/opt/java PATH="/opt/java/bin:${PATH}" \
    PYTHONDONTWRITEBYTECODE=1 \
    OMP_THREAD_LIMIT=2 OMP_NUM_THREADS=2 OPENBLAS_NUM_THREADS=2 MKL_NUM_THREADS=2 \
    OCR_TESSERACT_EXECUTABLE=/app/ocr/run OCR_MODEL_MANIFEST=/app/ocr/models.json
ARG QB_SOURCE_COMMIT=unknown
ENV QB_SOURCE_COMMIT=${QB_SOURCE_COMMIT}
ARG VCS_REF=unknown
LABEL org.opencontainers.image.source="https://github.com/javaDevJT/RouteListToTesla" \
    org.opencontainers.image.revision="${VCS_REF}"

USER 10001:10001
EXPOSE 10088
HEALTHCHECK --interval=30s --timeout=5s --start-period=45s --retries=3 \
    CMD curl --fail --silent http://127.0.0.1:10088/health >/dev/null || exit 1
CMD ["java", "-jar", "/app/app.jar"]
