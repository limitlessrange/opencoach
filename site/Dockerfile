# The public site opencoach.nl (ADR 0044 §8, amendment 2026-12-15): static files served by an unprivileged nginx on
# port 8080. TLS is the job of what sits in front (a Cloudflare tunnel for the home server).
FROM nginxinc/nginx-unprivileged:stable-alpine

COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY --chown=nginx:nginx index.html 404.html robots.txt /usr/share/nginx/html/
COPY --chown=nginx:nginx assets /usr/share/nginx/html/assets
COPY --chown=nginx:nginx en /usr/share/nginx/html/en
COPY --chown=nginx:nginx privacy /usr/share/nginx/html/privacy

EXPOSE 8080
HEALTHCHECK --interval=30s --timeout=3s --retries=3 CMD wget -q -O /dev/null http://127.0.0.1:8080/ || exit 1
