# The public site opencoach.nl (ADR 0044 §8, amendment 2026-12-15): static files served by an unprivileged nginx on
# port 8080. TLS is the job of what sits in front (a Cloudflare tunnel for the home server).
# nginx's own image by digest (ADR 0046 §1.6), not nginx-unprivileged: in December 2026 that one was two months behind, with
# critical vulnerabilities in nginx. Alpine's later fixes are added here. Without root nginx writes only in /tmp: the pid
# here, the rest in nginx.conf.
FROM nginx:stable-alpine@sha256:83cc137be6094da4a311e2882a048eb15d463ff06250f4c05dd611d27468bdce
RUN apk upgrade --no-cache \
    && sed -i -e '/^user /d' -e 's#^pid .*#pid /tmp/nginx.pid;#' /etc/nginx/nginx.conf \
    && grep -q '^pid /tmp/nginx.pid;$' /etc/nginx/nginx.conf
USER nginx

COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY --chown=nginx:nginx index.html 404.html robots.txt /usr/share/nginx/html/
COPY --chown=nginx:nginx assets /usr/share/nginx/html/assets
COPY --chown=nginx:nginx en /usr/share/nginx/html/en
COPY --chown=nginx:nginx privacy /usr/share/nginx/html/privacy

EXPOSE 8080
HEALTHCHECK --interval=30s --timeout=3s --retries=3 CMD wget -q -O /dev/null http://127.0.0.1:8080/ || exit 1
