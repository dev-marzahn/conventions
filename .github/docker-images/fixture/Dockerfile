FROM mirror.gcr.io/library/busybox:1.38.0 AS server
COPY www /www
CMD ["httpd", "-f", "-v", "-p", "8080", "-h", "/www"]

FROM server AS crashing
CMD ["sh", "-c", "echo 'the database is missing'; exit 3"]

FROM server AS unstartable
CMD ["/nope"]

FROM server AS customized
ENV APP_VERSION=dev KEPT=yes
LABEL org.opencontainers.image.version=dev kept=yes
HEALTHCHECK --interval=30s --start-interval=2s CMD true
ONBUILD RUN touch /triggered

FROM server AS random
RUN head -c 16 /dev/urandom >/random

FROM server AS arguments
ARG GREETING
RUN printf '%s' "$GREETING" >/greeting

FROM server AS secret
RUN --mount=type=secret,id=token \
    if [ -s /run/secrets/token ]; then md5sum </run/secrets/token; else echo 'no secret'; fi >/secret-seen

FROM server
