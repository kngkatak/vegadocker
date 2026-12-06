FROM python:3.12-slim

ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1

WORKDIR /app

RUN pip install --no-cache-dir vega-cli \
    && mkdir -p /root/.config/vega-drive-cli /downloads

VOLUME ["/root/.config/vega-drive-cli", "/downloads"]

EXPOSE 8765

CMD ["vega", "gui", "--host", "0.0.0.0", "--port", "8765", "--no-browser", "--server"]
