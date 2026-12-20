# LEAP 프로젝트 스킬

LEAP 저장소 안에서 Codex를 시작하면 `.agents/skills/`의 스킬을 사용할 수 있다. 기존 대화에 스킬이 보이지 않으면 최신 브랜치를 받은 뒤 새 작업을 열어 아래 호출명으로 실행한다. Figma와 Higgsfield는 각 작업의 연결 도구 목록에서 별도로 확인한다.

| 스킬 | 예시 요청 | 확인 사항 |
|---|---|---|
| [adversarial-spec](adversarial-spec/SKILL.md) | `$adversarial-spec docs/collect-test.md의 누락 조건을 단독 검토해 줘` | 현재 대화의 단독 검토에는 별도 API 키가 필요 없다. 추가 모델의 인증과 전송 범위는 별도로 확인한다. |
| [Taste](taste-skill/SKILL.md) | `$design-taste-frontend 웹 대시보드의 정보 위계를 검토해 줘` | 폴더명은 `taste-skill`이고 Codex 호출명은 `design-taste-frontend`다. 웹용 도구에는 Node.js 22 이상을 쓴다. |
| [Impeccable](impeccable/SKILL.md) | `$impeccable audit Android 수집 화면의 접근성과 오류 상태를 검토해 줘` | Compose 화면은 [Android 지침](impeccable/reference/android.md)과 [네이티브 검토 절차](impeccable/reference/audit.native.md)를 따른다. 웹 검출기 결과로 기기 검증을 대신할 수 없다. |

## 실행 확인

아래 명령은 저장소 루트에서 실행한다. Impeccable은 첫 실행에 GitHub에서 운영체제별 엔진을 받아 체크섬을 검증한다. 사용자 홈이 읽기 전용이면 먼저 다음과 같이 Git에서 제외된 캐시를 사용한다.

```bash
export IMPECCABLE_HOME="$PWD/.cache/impeccable"
export UV_CACHE_DIR="$PWD/.cache/uv"
```

다음 명령은 외부 모델을 호출하지 않는다.

```bash
bash .agents/skills/adversarial-spec/scripts/run.sh focus-areas
node .agents/skills/taste-skill/scripts/style.mjs dashboard "Budget overview" --seed 9 --json
sh .agents/skills/impeccable/scripts/impeccable --version
```

명세 검토 스크립트의 단위 시험은 아래 명령으로 실행한다. `uv`가 패키지를 받아야 하면 네트워크와 쓰기 가능한 캐시가 필요하다. 저장한 세션의 명세 원문이 담길 수 있는 `.adversarial-spec-checkpoints/`는 Git에서 제외한다.

```bash
uv run --no-project --with pytest --with-requirements .agents/skills/adversarial-spec/requirements.txt python -m pytest -q .agents/skills/adversarial-spec/scripts/tests
```

## 출처

- 사용자 제공 `adversarial-spec-repo.zip`을 LEAP과 Codex에 맞게 수정했다. [MIT](adversarial-spec/LICENSE)
- [Leonxlnx/taste-skill](https://github.com/Leonxlnx/taste-skill)의 공식 경량 패키지 `design-taste-frontend-2.6.0.zip`을 `taste-skill/`에 넣었다. [MIT](taste-skill/LICENSE) 및 폰트별 OFL 문서 포함.
- [pbakaus/impeccable 4.13.16](https://github.com/pbakaus/impeccable/tree/ba1ff6f68a9f5ac8b0ef3275214765a0ec41a83f/.agents/skills/impeccable)의 Codex용 스킬을 포함했다. [Apache 2.0](impeccable/LICENSE) 및 [제3자 고지](impeccable/NOTICE.md) 포함.
