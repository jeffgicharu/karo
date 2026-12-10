# The product site and web app, built beforehand into web/dist (npm run build in web/).
FROM nginxinc/nginx-unprivileged:1.31-alpine
LABEL org.opencontainers.image.source="https://github.com/jeffgicharu/karo" \
      dev.jeffgicharu.karo="web"
COPY infra/docker/web/default.conf /etc/nginx/conf.d/default.conf
COPY infra/docker/web/security-headers.conf /etc/nginx/snippets/security-headers.conf
COPY web/dist/ /usr/share/nginx/html/
