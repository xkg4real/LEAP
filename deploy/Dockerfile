# 저장소 루트에서 빌드한다: docker build -f deploy/Dockerfile .
# 질문 해석과 비서 서버에 필요한 파일만 넣는다. 비밀 값과 평가 결과는 이미지에 들어가지 않는다.
FROM python:3.12-slim

WORKDIR /app
COPY backend/requirements.txt backend/requirements.txt
RUN pip install --no-cache-dir -r backend/requirements.txt

COPY backend/__init__.py backend/__main__.py backend/app.py backend/assistant.py backend/integrity.py backend/leaks.py backend/limits.py backend/seal.py backend/sessions.py backend/
# agent.<판>.json은 이미 나간 앱이 쓰는 지침과 도구 목록이다. 없을 수도 있다.
COPY ml/agent.py ml/agent.json ml/agent.*.json ml/routing.py ml/vendors.py ml/wire.py ml/

# 횟수와 비용을 세는 파일 하나만 /data에 쓴다.
RUN useradd --system --uid 10001 leap && mkdir /data && chown leap /data
USER leap
ENV PYTHONUNBUFFERED=1 PYTHONDONTWRITEBYTECODE=1 LEAP_DATABASE=/data/limits.db
EXPOSE 8790
HEALTHCHECK --interval=30s --timeout=3s CMD ["python", "-c", "import urllib.request; urllib.request.urlopen('http://127.0.0.1:8790/health', timeout=2)"]
CMD ["python", "-m", "backend", "--host", "0.0.0.0"]
