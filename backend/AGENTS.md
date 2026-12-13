# AGENTS

이 디렉토리(`backend/`)는 에이전트가 빠르게 이해할 수 있도록 구성되어 있습니다. 저장소 공통 규칙은 루트 `AGENTS.md`를 따릅니다. 이 문서의 경로는 모두 `backend/` 기준입니다. `AGENTS.md`는 탐색 레이어로 사용하고, `docs/principles.md`를 제품 의도의 기준 문서로 두며, `backend/docs/`를 백엔드 맥락의 정식 위치로 취급합니다.

## 기준 파일

- `docs/principles.md`: 제품 의도, 핵심 원칙, 행위 경계, 비목표
- `README.md`: 사람 중심의 실행 방법, 로컬 설정
- `../docs/deploy.md`: 프런트엔드를 포함한 배포 이미지 빌드와 배포 절차
- `api-docs.yaml`: 저장소에 버전 관리되는 HTTP 계약

## 문맥 지도

- `docs/domain.md`: 용어, 엔티티, 불변 조건, 매칭 규칙, 프라이버시 규칙, 리포트/이미지 의미론
- `docs/architecture.md`: 패키지 책임, 요청 흐름, 인증 모델, API 표면, 테스트 배치의 큰 구조
- `docs/logging.md`: 로그 출력 위치, 보존 정책, 환경 변수, 요청 상관관계 ID 계약
- `docs/test/user-story.md`: 테스트 대상 유저 스토리와 도메인별 인수 조건의 출발점
- `docs/test/structure.md`: 테스트 파일 위치, 프로퍼티 배치, 테스트 메서드 네이밍과 작성 형식

## 작업 규칙

- 제품 의도와 구현 가이드가 충돌하면 `docs/principles.md`를 우선합니다.
- `controller -> service -> repository` 분리를 유지합니다.
- 컨트롤러는 얇게 유지하고, 비즈니스 결정은 리포지토리로 내리지 않습니다.
- API 경계는 DTO/form으로 유지하고, 도메인 엔티티를 직접 노출하지 않습니다.
- 테스트를 추가하거나 수정할 때는 먼저 `docs/test/user-story.md`에서 유저 스토리를 확인합니다.
- 테스트 코드는 `docs/test/structure.md`의 파일 위치, 프로퍼티 순서, 메서드 네이밍, given-when-then 형식을 따릅니다.
- 지속적 맥락이 바뀌면 해당 `docs/*.md`를 먼저 갱신하고, 탐색 구조가 바뀐 경우에만 `AGENTS.md`를 수정합니다.

## 빠른 명령어

- 앱 실행: `./gradlew bootRun`
- 전체 검사: `./gradlew clean check` (javac 경고는 오류, Error Prone, google-java-format 검사, 테스트)
- 포맷 적용: `./gradlew spotlessApply` (Java 파일을 고친 뒤 실행)
- 테스트 실행: `./gradlew clean test`
- 성능 테스트 실행: `./gradlew perfTest`
- 커버리지 생성: `./gradlew clean test jacocoTestReport`
- 단일 테스트 클래스 실행: `./gradlew test --tests "*TeamServiceMatchingAlgorithmTest"`
