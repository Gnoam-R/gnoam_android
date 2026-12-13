# 04. ViewModel + ViewModelProvider.Factory

> 생성자에 의존성(API, DB)이 필요한 ViewModel을 만드는 방법입니다. Factory가 생성 방법을 알려주고, ViewModelProvider가 화면 재생성 동안 인스턴스를 보관합니다.

## 1. 개념

- **ViewModel**: 화면 상태를 들고 있고 **구성 변경(회전, 다크 모드 전환 등)을 넘어 살아남는** 객체입니다. Activity가 다시 만들어져도 같은 인스턴스를 받습니다. Activity가 완전히 끝나면 `onCleared()`가 호출되고 `viewModelScope`가 취소됩니다.
- **ViewModelProvider**: `ViewModelStore`에 ViewModel이 없을 때만 Factory로 만듭니다. 있으면 그것을 돌려줍니다.
- **Factory가 필요한 이유**: 기본 Factory는 **인자 없는 생성자**만 호출할 수 있습니다. `SingleNetworkViewModel(apiHelper, dbHelper)`처럼 인자가 있으면 생성 방법을 직접 알려줘야 합니다.

```
Activity ──ViewModelProvider(this, factory)[VM::class]──▶ ViewModelStore
                                                         ├─ 있으면 → 기존 인스턴스
                                                         └─ 없으면 → factory.create(VM::class) 
SingleNetworkViewModel(apiHelper, dbHelper)
   └─ init { fetchUsers() }  apiHelper.getUsers(): Flow → LiveData<Resource<List<ApiUser>>>
```

Factory를 만드는 방법 비교:

| 방법 | 코드 | 비고 |
|---|---|---|
| **수동 `ViewModelProvider.Factory`** (이 예제) | `create()`에서 `isAssignableFrom`으로 분기 | 원리를 이해하기 좋음. ViewModel이 늘면 분기가 길어짐 |
| `viewModelFactory { initializer { … } }` DSL | lifecycle 2.5+ | [05](../05-Kotlin-Flow)에서 사용 |
| Hilt `@HiltViewModel` + `@Inject constructor` | Factory를 자동 생성 | 10번 예제 예정 |

## 2. Setting

```kotlin
plugins {
    alias(libs.plugins.ksp)                         // Room 코드 생성
}
dependencies {
    implementation(libs.androidx.lifecycle.viewmodel.ktx)   // viewModelScope
    implementation(libs.androidx.lifecycle.livedata.ktx)
    implementation(libs.retrofit); implementation(libs.converter.gson)
    implementation(libs.androidx.room.runtime); implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)                // ← 원래 빠져 있었음

    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.androidx.arch.core.testing)
}
android { testOptions { unitTests.isReturnDefaultValues = true } }  // JVM 테스트에서 android.util.Log
```
```xml
<uses-permission android:name="android.permission.INTERNET" />          <!-- ← 원래 없었음 -->
<activity android:name=".network.SingleNetworkActivity" android:exported="false" />  <!-- ← 원래 없었음 -->
```

## 3. 구현 단계

### Step 1. ViewModel: 생성자로 의존성 받기
```kotlin
class SingleNetworkViewModel(
    private val apiHelper: ApiHelper,
    private val dbHelper: DatabaseHelper
) : ViewModel() {
    private val users = MutableLiveData<Resource<List<ApiUser>>>()

    init { fetchUsers() }    // ViewModel이 "처음" 만들어질 때만 실행

    private fun fetchUsers() {
        viewModelScope.launch {
            users.postValue(Resource.loading(null))
            apiHelper.getUsers()
                .catch { e -> users.postValue(Resource.error(e.toString(), null)) }
                .collect { users.postValue(Resource.success(it)) }
        }
    }
    fun getUsers(): LiveData<Resource<List<ApiUser>>> = users
}
```

### Step 2. Factory
```kotlin
class ViewModelFactory(
    private val apiHelper: ApiHelper,
    private val dbHelper: DatabaseHelper
) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(SingleNetworkViewModel::class.java)) {
            return SingleNetworkViewModel(apiHelper, dbHelper) as T
        }
        throw IllegalArgumentException("Unknown class name")
    }
}
```

### Step 3. Activity에서 얻기
```kotlin
viewModel = ViewModelProvider(
    this,
    ViewModelFactory(
        ApiHelperImpl(RetrofitBuilder.apiService),
        DatabaseHelperImpl(DatabaseBuilder.getInstance(applicationContext))
    )
)[SingleNetworkViewModel::class.java]
```
⚠ `ViewModel(...)`로 직접 만들면 매번 새 인스턴스가 생겨서 화면이 다시 만들어질 때 상태가 사라집니다. 원래 `MainActivity`에 있던 `SingleNetworkActivity()` 직접 생성도 같은 종류의 실수라서 지웠습니다.

### Step 4. 상태별로 그리기
```kotlin
viewModel.getUsers().observe(this) {
    when (it.status) {
        Status.LOADING -> progressBar.visible / list.gone
        Status.SUCCESS -> adapter.addData(it.data)   // addData 안에서 notifyDataSetChanged()
        Status.ERROR   -> Toast(it.message)
    }
}
```

### Step 5. 가짜 의존성으로 ViewModel 테스트
```kotlin
val vm = SingleNetworkViewModel(FakeApiHelper(flowOf(users)), FakeDbHelper)
assertEquals(Status.SUCCESS, vm.getUsers().value!!.status)
```
생성자 주입 덕분에 Retrofit과 Room 없이 테스트할 수 있습니다. **이것이 Factory로 의존성을 넘기는 가장 큰 이점입니다.**

## 4. 실행 결과

아래는 2026-12-13 API 34 에뮬레이터에서 직접 확인한 결과입니다.

| 동작 | 결과 |
|---|---|
| "Single Network Call" 클릭 | mock API의 사용자 목록이 표시됨 (화면에 보이는 20행, 예: `Roman / rpenburton0@yellowbook.com`). 이름과 이메일이 각각 제자리에 나옴 |
| 다크 모드 전환(`adb shell cmd uimode night yes`)으로 Activity 재생성 | WindowManager가 `SingleNetworkActivity` relaunch를 기록했지만 `fetchUsers` 로그는 **한 번만** 찍힘(같은 ViewModel 인스턴스). 목록도 20행 그대로 |
| 수정 전 버전 | 버튼을 누르면 `ActivityNotFoundException: Unable to find explicit activity class …SingleNetworkActivity` 크래시 |

단위 테스트: `SingleNetworkViewModelTest` 3개 통과 (성공 → SUCCESS, 예외 → ERROR, 모르는 클래스 → Factory가 거부).

## 5. 이슈 사항 / 함정 (원래 코드에서 고친 것)

직접 재현한 것은 `ActivityNotFoundException`과 `Log not mocked` 두 가지입니다. 나머지는 원래 코드를 읽고 고친 것으로, 오류 메시지는 라이브러리의 알려진 동작이고 직접 띄워 보지는 않았습니다. 고친 뒤의 동작은 §4에서 확인했습니다.

| 증상 | 원인 | 해결 |
|---|---|---|
| 버튼을 누르면 크래시 `ActivityNotFoundException` | Manifest에 `SingleNetworkActivity` 선언 없음 | `<activity>` 추가 |
| 네트워크 실패 | `INTERNET` 권한 없음 | `<uses-permission>` 추가 |
| 목록이 안 나옴 | `setupUI()`를 호출하지 않고 observer가 비어 있었음. `addData` 뒤에 notify도 없었음 | 호출, 구현, `notifyDataSetChanged()` |
| 이메일 칸에 이름이 나옴 | 어댑터가 `textViewUserEmail`이 아니라 `textViewUserName`을 찾음 | ID 수정 |
| `Room.databaseBuilder().build()`에서 `RuntimeException: Cannot find implementation for AppDatabase` | Room 어노테이션 프로세서(room-compiler)가 없었음 | KSP + `ksp(room.compiler)` |
| Room 쿼리에서 `Cannot access database on the main thread` | 동기 DAO를 메인에서 collect하는 `flow{}`에서 호출 | `flowOn(Dispatchers.IO)` |
| 드물게 DB 인스턴스가 두 개 생김 | `@Volatile`과 락 안쪽의 재확인이 없는 double-checked locking | 둘 다 추가 |
| JVM 테스트에서 `Method d in android.util.Log not mocked` | ViewModel에 넣은 `Log.d` | `unitTests.isReturnDefaultValues = true` |

## 6. 면접 포인트

- **Q. ViewModel은 어떻게 회전을 넘어 살아남나요?**
  `ComponentActivity`는 구성 변경 때 `onRetainNonConfigurationInstance()`로 `ViewModelStore`를 새 Activity 인스턴스에 넘겨줍니다. 그래서 같은 키로 요청하면 같은 ViewModel이 나옵니다. `isChangingConfigurations`가 false인 진짜 종료에서만 `clear()`됩니다.
  - 꼬리 질문: 프로세스가 죽으면요? ViewModel도 사라집니다. 이때 복원하려면 `SavedStateHandle`이 필요합니다.
- **Q. 왜 Factory가 필요한가요?** 기본 Factory는 리플렉션으로 인자 없는 생성자를 부릅니다. 의존성을 생성자로 받으면(테스트 가능성) 생성 방법을 알려줘야 합니다. 이 역할을 Hilt는 자동으로, 이 예제는 수동으로 합니다.
- **Q. ViewModel에 Activity Context를 넘기면?** ViewModel이 Activity보다 오래 살아서 **누수**가 생깁니다. 필요하면 `applicationContext`나 `AndroidViewModel`을 씁니다.

## 7. 참고
- [ViewModel overview](https://developer.android.com/topic/libraries/architecture/viewmodel)
- [Create ViewModels with dependencies](https://developer.android.com/topic/libraries/architecture/viewmodel/viewmodel-factories)
- [Room — Add KSP](https://developer.android.com/training/data-storage/room#setup)
