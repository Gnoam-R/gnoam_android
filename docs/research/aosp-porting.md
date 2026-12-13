# AOSP 포팅 리서치 — 앱 개발자가 알아야 할 지점

> 2026-12-13 조사. 공식 문서(source.android.com)를 기준으로 정리했고, 직접 빌드하거나 부팅해 보지는 않았습니다. 확인 수준은 각 절에 표시했습니다.

## 0. 결론 먼저

| 질문 | 답 |
|---|---|
| 이 Mac에서 AOSP를 빌드할 수 있나? | **아니요.** 공식 요구 사항은 64비트 x86 Linux, 디스크 여유 400GB(받기 250 + 빌드 150), RAM 64GB입니다. 이 Mac은 arm64 macOS, RAM 16GB, 여유 42GB입니다(`uname -m`, `sysctl`, `df`로 확인). |
| 하드웨어 없이 포팅 흐름을 연습하려면? | Linux 빌드 서버에서 **Cuttlefish**(가상 기기)를 빌드해 띄웁니다. 실제 보드 없이 device tree, HAL, sepolicy 수정을 돌려 볼 수 있습니다. |
| 이 저장소에서 할 수 있는 것은? | AOSP 없이 앱 쪽에서 닿는 부분: AIDL(06), 차량 속성 `CarPropertyManager`(Pleos 에뮬레이터), 권한·서명 모델, 시스템 서비스 dumpsys 읽기. §7에 정리했습니다. |
| 어느 브랜치를 받나? | 2025-03-27부터 Google은 `aosp-main` 대신 **`android-latest-release`** 를 권장합니다. |

## 1. "포팅"이 하는 일

새 하드웨어(SoC·보드)에서 Android가 돌게 만드는 작업입니다. 아래 계층을 **밑에서부터** 올립니다.

```
┌──────────────────────────────────────────────┐
│ 앱 (APK)                                       │ ← 우리가 보통 만지는 곳
├──────────────────────────────────────────────┤
│ Framework (system_server, Java API)  /system  │  Google·AOSP 제공 (GSI로 교체 가능)
├──────────────────── HAL 경계 (Treble) ─────────┤
│ HAL 구현 (AIDL HAL 서비스)          /vendor   │  SoC·OEM 이 작성
├──────────────────────────────────────────────┤
│ init, ueventd, SELinux 정책, init.rc            │
├──────────────────────────────────────────────┤
│ Linux 커널 (GKI) + 벤더 커널 모듈               │
├──────────────────────────────────────────────┤
│ 부트로더 (AVB 검증)                              │
└──────────────────────────────────────────────┘
```

| 단계 | 하는 일 | 대표 결과물 |
|---|---|---|
| 1. 부트로더·커널 | 커널이 뜨고 콘솔이 나오게 | GKI + `vendor_boot`의 벤더 모듈, 디바이스 트리(dtb) |
| 2. init | 파티션 마운트, 서비스 시작 | `init.<device>.rc`, `fstab.<device>`, `ueventd.rc` |
| 3. SELinux | enforcing에서 거부 없이 부팅 | `sepolicy/` (file_contexts, *.te) |
| 4. HAL | 하드웨어 기능을 프레임워크에 노출 | AIDL HAL 서비스, VINTF manifest |
| 5. 프레임워크 | 부팅 애니메이션 → 홈 화면 | 제품 makefile, overlay |
| 6. 인증 | 호환성 확인 | CTS, VTS, GSI로 부팅해 보기 |

## 2. 빌드 시스템과 device tree

확인 수준: 공식 문서를 읽음(실행 안 함).

```bash
repo init -u https://android.googlesource.com/platform/manifest -b android-latest-release
```
```bash
repo sync -c -j8
```
```bash
source build/envsetup.sh && lunch <product>-<release>-<variant> && m
```
- `lunch` 타깃은 `제품-릴리스-변형` 형식입니다. 변형은 `user`(출시), `userdebug`(root 가능 디버그), `eng`(개발)입니다. Cuttlefish 문서의 x86_64 폰 타깃 이름은 `aosp_cf_x86_64_only_phone`입니다(이미지 파일 이름은 `aosp_cf_x86_64_phone-img-*.zip`). 실제 이름은 받은 브랜치에서 `lunch`로 확인해야 합니다.
- 모듈 정의는 **Soong(`Android.bp`, 선언형)** 이 기본이고, 제품·보드 설정은 아직 **Make(`*.mk`)** 입니다.

새 기기는 `device/<회사>/<기기>/` 아래에 둡니다.

```
device/acme/board1/
├── AndroidProducts.mk      ← PRODUCT_MAKEFILES, COMMON_LUNCH_CHOICES
├── board1.mk                ← 제품: 넣을 패키지, 속성, 상속할 기본 제품
├── BoardConfig.mk           ← 보드: CPU 아키텍처, 파티션 크기, 커널, sepolicy 경로
├── device.mk                ← 기기 공통 PRODUCT_* (HAL 패키지, init rc 복사)
├── init.board1.rc           ← 벤더 서비스 시작 규칙
├── fstab.board1             ← 파티션 마운트 표
├── manifest.xml             ← VINTF: 이 vendor 가 제공하는 HAL 목록
├── compatibility_matrix.xml ← VINTF: vendor 가 framework 에 요구하는 것
├── sepolicy/                ← 기기 전용 SELinux 정책
└── overlay/                 ← 프레임워크 리소스 덮어쓰기 (config.xml 등)
```
`BoardConfig.mk`의 이름은 보드 이름에서 정해지고, 빌드 시스템이 이 이름으로 파일을 찾습니다(공식 "Add a new device").

## 3. Treble: system과 vendor를 나눈 이유

- Android 8에서 도입되었습니다. **framework(`/system`)와 vendor 구현(`/vendor`)을 안정된 인터페이스로 분리**해서, SoC 벤더 코드를 다시 만들지 않고 OS를 올릴 수 있게 했습니다.
- 둘 사이의 약속은 **VINTF**입니다. vendor는 `manifest.xml`에 "이 HAL을 이 버전으로 제공"한다고 적고, framework는 compatibility matrix로 "이 HAL이 필요"하다고 적습니다. 부팅·OTA 때 둘이 맞는지 검사합니다. 공식 문서는 빌드가 만든 manifest가 실제 vendor 이미지와 다를 수 있어 **사람이 확인해야 한다**고 경고합니다.
- 검증 방법: Google의 **GSI(Generic System Image)** 를 기기에 올려 부팅되는지 봅니다. 부팅된다면 vendor 쪽이 Treble 인터페이스를 잘 지킨 것입니다.
- 파티션: `system`, `system_ext`, `product`(OEM 앱), `vendor`, `odm`(보드 변형), `vendor_boot`(Android 11+, 벤더 ramdisk와 모듈).
- **VNDK는 Android 15에서 deprecated** 되었습니다. 예전 VNDK 라이브러리는 다른 vendor·product 라이브러리와 같게 취급하고, vendor를 15로 빌드하면 `ro.vndk.version` 속성이 사라집니다. LL-NDK는 영향이 없습니다. 오래된 포팅 글의 `BOARD_VNDK_VERSION := current` 같은 설정은 최신 브랜치에서는 그대로 맞지 않을 수 있습니다(변수 자체가 없어졌는지는 확인하지 못함).

## 4. HAL: HIDL에서 AIDL로

| | HIDL (구) | **AIDL HAL (현재)** |
|---|---|---|
| 정의 | `.hal` | `.aidl` + `aidl_interface { stability: "vintf" }` |
| 버전 관리 | 패키지 버전 `@1.0` | 인터페이스 버전 + API 동결(frozen) |
| 앱 개발과의 관계 | 별도 언어 | **06 AIDL 예제와 같은 언어**. 차이는 `stability: "vintf"` 표시, API 동결, VINTF manifest에 선언하고 `<인터페이스>/default` 같은 이름으로 서비스 매니저에 등록하는 점 |

예: 차량용 **VHAL**(Vehicle HAL)은 Android 13에서 AIDL(`IVehicle.aidl`)로 바뀌었습니다. 공식 문서는 새 구현은 반드시(MUST) AIDL로 하라고 합니다. Java 앱은 `CarPropertyManager`로 VHAL 속성(차속, 기어, 공조 등)을 읽고 구독합니다.

```
앱 ── CarPropertyManager ── CarService(system) ── IVehicle (AIDL HAL, vendor) ── 차량 CAN 등
```

## 5. 커널: GKI

- **GKI(Generic Kernel Image)** 는 Google이 빌드한 공통 커널이고, SoC·기기별 기능은 **벤더 모듈**(.ko)로 넣습니다. 둘 사이는 KMI(Kernel Module Interface)로 고정되어, 벤더 모듈을 GKI와 따로 업데이트할 수 있습니다.
- GKI 모듈에는 protected와 unprotected가 있습니다. **protected 모듈은 벤더 모듈로 덮어쓸 수 없습니다.**
- 부팅 초기에 필요한 모듈은 `vendor_boot`에, 나머지는 `vendor`에 둡니다. `vendor_boot`에서 읽는 모듈이 많으면 부팅 시간이 늘어납니다.

## 6. init과 SELinux

- `init.<device>.rc` 예:
  ```
  service vendor.acme_hal /vendor/bin/hw/android.hardware.acme-service
      class hal
      user system
      group system
  on boot
      chown system system /sys/class/acme/enable
  ```
- SELinux가 enforcing이면, 새 서비스·파일·속성마다 **타입 정의와 허용 규칙**이 필요합니다(`file_contexts`, `<service>.te`, `service_contexts`, `property_contexts`).
- `audit2allow`로 거부 로그를 규칙으로 바꾸기 쉽지만, 기계적으로 넣으면 `neverallow`에 걸리거나 권한이 과하게 열립니다. 거부 로그는 `adb logcat | grep avc:`로 봅니다.

## 7. 이 저장소에서 연결할 수 있는 것

| AOSP 개념 | 앱에서 체험하는 방법 | 가능 여부 |
|---|---|---|
| Binder / AIDL | [06 AIDL](../../06-AIDL-Service-Broadcast) — 같은 AIDL 언어, 앱 사이 IPC | ✅ 완료 |
| VHAL | `android.car` 라이브러리 + `CarPropertyManager`로 Pleos 에뮬레이터의 차속·기어 속성 읽기 | 후보 (로드맵 25) |
| 시스템 서비스 | `adb shell dumpsys <서비스>`, `cmd <서비스>`로 상태 읽기(19 BLE에서 `bluetooth_manager` 사용) | ✅ 19에서 사용 |
| 서명·권한 모델 | `signature` 권한(06), privileged 권한은 플랫폼 서명이 필요해 에뮬레이터 production 이미지에서는 불가 | 부분 |
| init.rc·SELinux·HAL 구현 | AOSP 트리가 필요 | ❌ Linux 빌드 서버 필요 |

## 8. 실제로 해 보려면 (Linux 서버가 생겼을 때의 순서)

1. Ubuntu x86_64, RAM 64GB, 디스크 400GB+ 준비. `repo` 설치.
2. `android-latest-release`를 받아 Cuttlefish 타깃을 그대로 빌드하고 `launch_cvd --daemon`으로 부팅, `https://localhost:8443`(WebRTC)로 화면 확인.
3. Cuttlefish 문서의 "Create a custom device"를 따라 `device/` 아래에 자기 제품을 하나 만든다.
4. 그 제품에 간단한 AIDL HAL(예: LED on/off를 흉내 내는 서비스) + `init.rc` + `sepolicy` + VINTF manifest를 추가한다.
5. 06의 클라이언트처럼 앱(또는 시스템 앱)에서 그 HAL을 쓰는 서비스까지 연결한다.
6. VTS의 해당 HAL 테스트로 검증한다.

## 확인하지 못한 것
- 위 명령과 파일 이름을 실제로 실행해 보지 않았습니다(빌드 환경 없음).
- `BOARD_VNDK_VERSION` 변수가 최신 브랜치에서 완전히 없어졌는지.
- 현재 `android-latest-release`가 가리키는 정확한 태그(검색 결과에 android16/17 표기가 섞여 있었음).

## 참고
- [Hardware and software requirements](https://source.android.com/docs/setup/requirements)
- [Download the Android source (android-latest-release 안내)](https://source.android.com/docs/setup/download)
- [Add a new device](https://source.android.com/docs/setup/add-device)
- [VINTF — Additional resources](https://source.android.com/docs/core/architecture/vintf/resources)
- [VNDK overview (Android 15 deprecation)](https://source.android.com/docs/core/architecture/vndk) · [Android 15 release notes](https://source.android.com/docs/whatsnew/android-15-release)
- [Kernel modules overview (GKI)](https://source.android.com/docs/core/architecture/kernel/modules) · [Vendor boot partitions](https://source.android.com/devices/bootloader/partitions/vendor-boot-partitions)
- [Cuttlefish — Get started](https://source.android.com/docs/devices/cuttlefish/get-started) · [Create a custom device](https://source.android.com/docs/devices/cuttlefish/custom-device)
- [Vehicle HAL](https://source.android.com/docs/automotive/vhal) · [Vehicle properties](https://source.android.com/docs/automotive/vhal/properties)
