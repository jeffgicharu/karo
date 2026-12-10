# The files a release needs on the server besides images. deploy.sh pulls this image by the release's
# git SHA and copies /bundle out, so the server always runs the compose file that was reviewed with
# the code it deploys.
FROM scratch
LABEL org.opencontainers.image.source="https://github.com/jeffgicharu/karo" \
      dev.jeffgicharu.karo="bundle"
COPY infra/deploy/compose.yaml /bundle/compose.yaml
