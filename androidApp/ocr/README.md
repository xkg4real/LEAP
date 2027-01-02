# 체험판 OCR의 16KB 페이지 지원

체험판만 기존 한국어 모델과 tess-two 9.1.0을 사용한다. 원본 AAR의 x86_64 라이브러리 4개는 4KB 정렬이다. `previewOcr`가 그 ABI만 같은 태그에서 다시 빌드한 파일로 조립한다. Java API, ARM64, ARMv7, x86은 Maven Central의 원본을 유지한다. 일반 앱 빌드에는 NDK나 추가 저장소가 필요하지 않다.

## 출처

- [tess-two 9.1.0](https://github.com/rmtheis/tess-two/tree/9.1.0) 태그의 커밋은 `02a95faf971e663a42f4419f3092eb9faeb33376`이다. 소스 압축 파일의 SHA-256은 `rebuild.sh`가 검사한다.
- [원본 AAR](https://repo.maven.apache.org/maven2/com/rmtheis/tess-two/9.1.0/tess-two-9.1.0.aar)의 SHA-256은 `99f307367539699e3fddd09e0f27f24af14655c545b7b8ccea29277266c10ad8`이다.
- 이 저장소의 x86_64.zip은 Linux x86_64의 Android NDK r27d(27.3.13750724)에서 원본 소스 그대로 Android API 26과 유연한 페이지 크기 옵션을 사용해 빌드했다. 4개 라이브러리와 관련한 고지는 [체험판 라이선스](../src/preview/assets/OCR-LICENSE.txt)에 있다.
- 배포한 x86_64.zip의 SHA-256은 `1acbf79f2813df42237a1eaef092147885cf46315a18782226ddf9ec6d84ed81`이다. 다른 빌드 경로나 압축 환경에서는 ZIP 해시가 달라질 수 있다.

## 검사와 재빌드

저장소 루트에서 실행한다. Python 3 표준 라이브러리 검사로 한국어 모델과 4개 ABI의 포함 여부, 모든 64비트 네이티브 파일의 ELF 적재 구간을 확인한다. zipalign은 APK 안의 파일 위치를 검사한다. CI도 체험판에 두 검사를 적용한다.

```bash
./gradlew :androidApp:assemblePreview
python3 androidApp/ocr/verify.py androidApp/build/outputs/apk/preview/*.apk
"${ANDROID_HOME}/build-tools/37.0.0/zipalign" -c -P 16 4 androidApp/build/outputs/apk/preview/*.apk
```

다시 빌드할 때는 Android NDK r27d를 설치하고 `ANDROID_NDK_HOME`을 해당 디렉터리로 설정한다. `bash androidApp/ocr/rebuild.sh`는 고정한 소스를 다운로드하고 확인한 뒤 x86_64.zip을 교체한다. 오프라인에서는 첫 인수로 해당 소스 압축 파일 경로를 넘긴다. 교체 후 위 검사를 다시 실행하고, 4KB·16KB 기기에서 동일한 합성 명세서의 금액을 원문과 대조한다.
