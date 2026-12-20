# LEAP 작업 지침

- 기획, 요구사항, 기술 명세를 작성하거나 검토할 때 [adversarial-spec](.agents/skills/adversarial-spec/SKILL.md)을 사용한다. 예를 들어 `$adversarial-spec docs/collect-test.md에서 검증 기준이 빠진 부분을 찾아줘`로 호출할 수 있다.
- 기본은 현재 대화에서 하는 검토다. 외부 모델에는 사용자가 승인한 범위만 보낸다. 개인 결제 정보와 실제 알림 원문은 기기 밖으로 보내지 않는다.
- UI/UX 작업은 사용 가능한 스킬과 연결 도구 목록에서 Figma, Higgsfield, Taste, Impeccable을 확인하고 작업에 맞는 도구를 사용한다. 사용할 수 없으면 확인한 이유를 밝힌다.
- Android와 iOS 화면은 [Impeccable](.agents/skills/impeccable/SKILL.md)의 네이티브 검토 절차를 따른다. 웹 화면과 대시보드에는 [Taste](.agents/skills/taste-skill/SKILL.md)를 활용한다. Taste의 호출명은 `$design-taste-frontend`다.
- 사용자 홈에 쓸 수 없는 환경에서는 [스킬 실행 안내](.agents/skills/README.md)에 따라 필요한 캐시를 지정한다.
