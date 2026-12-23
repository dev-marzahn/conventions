FROM busybox:1.37
ARG BUILD_VERSION
ENV BUILD_VERSION=$BUILD_VERSION
COPY report-version /usr/local/bin/report-version
CMD ["report-version"]
