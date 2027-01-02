#!/bin/sh
# 서버 이미지에 넣을 꾸러미의 버전과 해시를 backend/requirements.lock에 다시 적는다. requirements.txt에 적힌 버전은 그대로 두고, 딸려 오는 것은 그날의 최신판으로 올린다.
# uv가 필요하다. httpx는 시험에만 쓰므로 이미지에 넣지 않는다.
cd "$(dirname "$0")/.." || exit 1
grep -v '^httpx' backend/requirements.txt |
  uv pip compile - --quiet --upgrade --generate-hashes --python-version 3.12 --python-platform linux \
    --custom-compile-command 'sh deploy/lock.sh' --output-file backend/requirements.lock
