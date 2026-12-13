# 로드맵에 빠진 주제 조사

> 2026-12-13. 기존 로드맵(07~18)은 **앱 아키텍처**(MVVM, Flow, Hilt, Compose, Clean Architecture) 중심이었습니다. 이 저장소가 다루기 시작한 AIDL(06)과 BLE(19)는 **플랫폼·시스템** 쪽 주제이고, 실행 검증 기기도 차량용(Pleos, Android Automotive) 에뮬레이터입니다. 그래서 그 방향에서 빠진 주제를 찾았습니다.

## 고른 기준

1. 안드로이드 플랫폼·시스템·차량 개발 면접에서 자주 나오고, 앱 아키텍처 주제(07~18)와 겹치지 않는다.
2. **이 Mac과 로컬 에뮬레이터로 실행해 확인할 수 있다.** 안 되면 그 사실을 표에 적는다.
3. 이미 있는 예제(06 AIDL, 19 BLE)와 이어진다.

## 후보

| # | 주제 | 왜 필요한가 | 핵심 내용 | 검증 방법 | 선행 |
|---|---|---|---|---|---|
| 19 | **BLE** (완료) | 차량·웨어러블 연동의 기본 | Peripheral/Central, GATT, CCCD, MTU, 작업 큐 | 에뮬레이터 2대(netsim) ✅ | — |
| 20 | BLE 보안과 페어링 | 19는 암호화 없는 연결만 다룸 | bonding, 암호화가 필요한 특성(`PERMISSION_READ_ENCRYPTED`), 페어링 브로드캐스트, Android 16 bond loss 인텐트(`ACTION_KEY_MISSING`) | 에뮬레이터 2대. 가상 컨트롤러가 페어링을 지원하는지 먼저 확인해야 함 | 19 |
| 21 | Binder 심화 | 06은 AIDL 사용법까지만 다룸 | Binder 스레드 풀(최대 16), 트랜잭션 버퍼(약 1MB)와 `TransactionTooLargeException`, oneway 큐잉, `dumpsys`로 서비스 보기 | 에뮬레이터 1대 | 06 |
| 22 | 프로세스와 메모리 | ViewModel(04)이 못 막는 "프로세스 죽음" | 프로세스 우선순위, LMK, `SavedStateHandle` 복원, `onTrimMemory`. `adb shell am kill`로 재현 | 에뮬레이터 1대 | 04 |
| 23 | 성능 분석 | ANR·버벅임 원인을 찾는 도구 | StrictMode, ANR 재현과 `traces`, Perfetto 트레이스, Baseline Profile 개념 | 에뮬레이터 1대 + Perfetto UI | 01, 02 |
| 24 | 권한·보안 모델 | 06의 signature 권한, 19의 런타임 권한을 묶어 정리 | normal/dangerous/signature/privileged, 런타임 권한 흐름, 패키지 가시성(`<queries>`), PendingIntent mutability, exported 규칙 | 에뮬레이터 1대. privileged는 플랫폼 서명이 필요해 이 이미지에서는 불가 | 06, 19 |
| 25 | **Android Automotive: 차량 속성** | 검증 기기가 차량 이미지라 바로 실습 가능 | `android.car` 라이브러리, `CarPropertyManager`로 차속·기어 등 VHAL 속성 읽기·구독, 권한(`CAR_SPEED` 등), 주행 중 UX 제한 | Pleos 에뮬레이터. 에뮬레이터의 VHAL 속성 값 바꾸기는 확인 필요 | 08 |
| 26 | NDK / JNI 기초 | HAL·네이티브 라이브러리와 닿는 첫 단계 | CMake, `external fun`, JNI 참조 관리, 크래시 tombstone 읽기 | 에뮬레이터 1대 | — |
| 27 | AOSP 포팅 실습 | [리서치 문서](aosp-porting.md)의 실습 버전 | Cuttlefish 빌드, `device/` 제품 추가, AIDL HAL + init.rc + sepolicy | **Linux 빌드 서버 필요**(이 Mac 불가) | 06, 21 |

## 우선순위 제안

1. **25 차량 속성**: 지금 가진 기기로 바로 검증할 수 있고, 차량 플랫폼 경험과 바로 이어집니다.
2. **21 Binder 심화**: 06에 이어서, AOSP(HAL도 Binder)로 가는 다리입니다.
3. **20 BLE 보안**: 19에 이어서. 단, 가상 블루투스가 페어링을 지원하는지 먼저 확인해야 합니다.
4. 22·23·24·26은 앱 아키텍처 주제(07~)와 번갈아 진행할 수 있습니다.
5. 27은 빌드 서버가 생기면 진행합니다.

## 확인하지 못한 것
- 20: netsim 가상 컨트롤러에서 페어링·암호화가 되는지.
- 25: Pleos 에뮬레이터에서 앱이 `android.car` API에 접근할 수 있는지, 에뮬레이터에서 VHAL 속성 값을 바꿀 수 있는지.
- 21의 수치(스레드 16개, 버퍼 약 1MB)는 널리 알려진 값이고, 이 기기에서 직접 재지 않았습니다.
