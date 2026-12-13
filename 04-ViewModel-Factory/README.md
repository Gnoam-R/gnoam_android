# 04. ViewModel + ViewModelProvider.Factory

> 생성자에 의존성(API, DB)이 필요한 ViewModel을 만드는 방법입니다. Factory는 만드는 방법을 알려주고, ViewModelProvider는 화면이 다시 만들어지는 동안 인스턴스를 보관합니다.

| 메인 | 목록 | 다크 모드로 재생성한 뒤 (네트워크 재호출 없음) |
|---|---|---|
| ![main](docs/images/01-main.png) | ![list](docs/images/02-list.png) | ![recreate](docs/images/03-after-recreate-dark.png) |

## 0. 이 예제에서 하는 작업

| 순서 | 작업 | 파일 |
|---|---|---|
| 1 | KSP 플러그인, Retrofit·Room·lifecycle·테스트 의존성 추가 | `build.gradle.kts`, `app/build.gradle.kts` |
| 2 | Manifest에 INTERNET 권한과 두 번째 Activity 선언 | `AndroidManifest.xml` |
| 3 | 네트워크 계층: Retrofit `ApiService` → Flow로 감싼 `ApiHelper` | `api/` |
| 4 | DB 계층: Room Entity·DAO·Database, 빌드해서 `_Impl` 생성 확인 | `local/` |
| 5 | 화면 상태 래퍼 `Resource`/`Status` | `util/` |
| 6 | 생성자로 의존성을 받는 `SingleNetworkViewModel` | `network/SingleNetworkViewModel.kt` |
| 7 | 그 ViewModel을 만드는 `ViewModelFactory` | `util/ViewModelFactory.kt` |
| 8 | Activity에서 `ViewModelProvider(this, factory)`로 얻고 상태별로 그리기 | `network/SingleNetworkActivity.kt` |
| 9 | 가짜(Fake) 의존성으로 ViewModel 단위 테스트 | `SingleNetworkViewModelTest.kt` |
| 10 | 실행하고, 구성 변경 후에도 ViewModel이 유지되는지 확인 | — |

```
04-ViewModel-Factory/app/src/main/java/com/gnoam/viewmodelfactory/
├── MainActivity.kt                  ← 버튼 하나 → SingleNetworkActivity
├── api/   ApiService · RetrofitBuilder · ApiHelper · ApiHelperImpl
├── local/ Entity/User · Dao/UserDao · AppDatabase · DatabaseBuilder · DatabaseHelper(Impl)
├── base/  ApiUserAdapter            ← RecyclerView 어댑터
├── util/  ApiUser · Resource · Status · ViewModelFactory
└── network/ SingleNetworkActivity · SingleNetworkViewModel
```

## 1. 개념

- **ViewModel**: 화면 상태를 들고 있고 **구성 변경(회전, 다크 모드 등)을 넘어 살아남습니다.** Activity가 완전히 끝나면 `onCleared()`가 호출되고 `viewModelScope`가 취소됩니다.
- **ViewModelProvider**: `ViewModelStore`에 해당 ViewModel이 없을 때만 Factory로 만들고, 있으면 기존 것을 돌려줍니다.
- **Factory가 필요한 이유**: 기본 Factory는 **인자 없는 생성자**만 호출할 수 있습니다. `SingleNetworkViewModel(apiHelper, dbHelper)`처럼 인자가 있으면 생성 방법을 알려줘야 합니다.

```
Activity ──ViewModelProvider(this, factory)[VM::class]──▶ ViewModelStore
                                                         ├─ 있으면 → 기존 인스턴스 (재생성 시)
                                                         └─ 없으면 → factory.create(VM::class)
SingleNetworkViewModel.init { fetchUsers() }
   apiHelper.getUsers(): Flow ──collect──▶ MutableLiveData<Resource<List<ApiUser>>> ──observe──▶ Activity
```

| Factory를 만드는 방법 | 비고 |
|---|---|
| **수동 `ViewModelProvider.Factory`** (이 예제) | 원리를 이해하기 좋음. ViewModel이 늘면 분기가 길어짐 |
| `viewModelFactory { initializer { … } }` DSL | lifecycle 2.5 이상 → [05](../05-Kotlin-Flow) |
| Hilt `@HiltViewModel` | Factory를 자동 생성 (10번 예제 예정) |

## 2. Setting

### 2-1. KSP 플러그인과 의존성
📁 `build.gradle.kts` (프로젝트 루트)
```kotlin
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.ksp) apply false
}
```
📁 `app/build.gradle.kts`
```kotlin
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.ksp)                         // Room 코드 생성용
}
android {
    testOptions { unitTests.isReturnDefaultValues = true }   // JVM 테스트에서 android.util.Log 허용
}
dependencies {
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)   // ViewModel, viewModelScope
    implementation(libs.androidx.lifecycle.livedata.ktx)
    implementation(libs.androidx.recyclerview)
    implementation(libs.glide)
    implementation(libs.retrofit)
    implementation(libs.converter.gson)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)                // ← 원래 빠져 있었음

    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.androidx.arch.core.testing)
}
```

### 2-2. Manifest
📁 `app/src/main/AndroidManifest.xml`
```xml
<uses-permission android:name="android.permission.INTERNET" />          <!-- ← 원래 없었음 -->
<application ...>
    <activity android:name=".MainActivity" android:exported="true"> ... </activity>
    <activity android:name=".network.SingleNetworkActivity"
              android:exported="false" />                                <!-- ← 원래 없었음 -->
</application>
```

## 3. 구현 단계

### Step 1. 네트워크 계층
📁 `api/ApiService.kt`, `api/RetrofitBuilder.kt`, `api/ApiHelper.kt`, `api/ApiHelperImpl.kt`

1. Retrofit 인터페이스를 `suspend` 함수로 선언합니다.
2. `ApiHelper` 인터페이스를 두고 구현체에서 `flow { emit(...) }`로 감쌉니다. 인터페이스로 두는 이유는 테스트에서 가짜로 바꿔 끼우기 위해서입니다(Step 7).

```kotlin
interface ApiService {
    @GET("users") suspend fun getUsers(): List<ApiUser>
    @GET("more-users") suspend fun getMoreUsers(): List<ApiUser>
    @GET("error") suspend fun getUsersWithError(): List<ApiUser>
}

object RetrofitBuilder {
    private const val BASE_URL = "https://5e510330f2c0d300147c034c.mockapi.io/"
    val apiService: ApiService = Retrofit.Builder().baseUrl(BASE_URL)
        .addConverterFactory(GsonConverterFactory.create()).build().create(ApiService::class.java)
}

class ApiHelperImpl(private val apiService: ApiService) : ApiHelper {
    override fun getUsers() = flow { emit(apiService.getUsers()) }
    ...
}
```

### Step 2. DB 계층 (Room)
📁 `local/Entity/User.kt`, `local/Dao/UserDao.kt`, `local/AppDatabase.kt`, `local/DatabaseBuilder.kt`, `local/DatabaseHelperImpl.kt`

```kotlin
@Entity data class User(@PrimaryKey val id: Int, @ColumnInfo(name = "name") val name: String?, ...)

@Dao interface UserDao {
    @Query("SELECT * FROM user") fun getAll(): List<User>
    @Insert fun insertAll(users: List<User>)
}

@Database(entities = [User::class], version = 1, exportSchema = false)
abstract class AppDatabase : RoomDatabase() { abstract fun userDao(): UserDao }
```

✅ **빌드해서 확인**: `./gradlew assembleDebug`를 실행하면 KSP가 구현 클래스를 생성합니다. **이 파일이 없으면 `Room.databaseBuilder().build()`에서 런타임 크래시가 납니다**(원래 코드가 그 상태였습니다).
```
app/build/generated/ksp/debug/java/com/gnoam/viewmodelfactory/local/AppDatabase_Impl.java
app/build/generated/ksp/debug/java/com/gnoam/viewmodelfactory/local/Dao/UserDao_Impl.java
```
```java
public final class AppDatabase_Impl extends AppDatabase {
    ... db.execSQL("CREATE TABLE IF NOT EXISTS `User` (`id` INTEGER NOT NULL, `name` TEXT, `email` TEXT, `avatar` TEXT, PRIMARY KEY(`id`))");
}
public final class UserDao_Impl implements UserDao {
    ... return "INSERT OR ABORT INTO `User` (`id`,`name`,`email`,`avatar`) VALUES (?,?,?,?)";
    public List<User> getAll() { final String _sql = "SELECT * FROM user"; ... }
}
```

DAO가 동기 함수이므로, Flow로 감쌀 때 IO 스레드에서 돌게 합니다. 싱글톤은 `@Volatile`과 락 안쪽의 재확인으로 만듭니다.
```kotlin
override fun getUsers(): Flow<List<User>> =
    flow { emit(appDatabase.userDao().getAll()) }.flowOn(Dispatchers.IO)

object DatabaseBuilder {
    @Volatile private var INSTANCE: AppDatabase? = null
    fun getInstance(context: Context): AppDatabase =
        INSTANCE ?: synchronized(this) { INSTANCE ?: buildRoomDB(context).also { INSTANCE = it } }
}
```

### Step 3. 화면 상태 래퍼
📁 `util/Status.kt`, `util/Resource.kt`
```kotlin
enum class Status { SUCCESS, ERROR, LOADING }

data class Resource<out T>(val status: Status, val data: T?, val message: String?) {
    companion object {
        fun <T> success(data: T?) = Resource(Status.SUCCESS, data, null)
        fun <T> error(msg: String, data: T?) = Resource(Status.ERROR, data, msg)
        fun <T> loading(data: T?) = Resource(Status.LOADING, data, null)
    }
}
```

### Step 4. ViewModel: 생성자로 의존성 받기
📁 `network/SingleNetworkViewModel.kt`
```kotlin
class SingleNetworkViewModel(
    private val apiHelper: ApiHelper,
    private val dbHelper: DatabaseHelper
) : ViewModel() {
    private val users = MutableLiveData<Resource<List<ApiUser>>>()

    init { fetchUsers() }                   // ViewModel이 "처음" 만들어질 때만

    private fun fetchUsers() {
        Log.d("SingleNetworkViewModel", "fetchUsers: 네트워크 요청 (ViewModel@${hashCode()})")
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

### Step 5. Factory
📁 `util/ViewModelFactory.kt`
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

### Step 6. Activity: ViewModel 얻고 상태별로 그리기
📁 `network/SingleNetworkActivity.kt`

1. `setupUI()`: RecyclerView에 LayoutManager, 어댑터, 구분선을 붙입니다. 원래 코드는 이 함수를 **호출하지 않았습니다**.
2. `setupViewModel()`: `ViewModelProvider(this, factory)`로 얻습니다.
3. `setupObserver()`: 상태별로 ProgressBar, 목록, Toast를 보여줍니다. 원래 코드는 이 부분이 **비어 있었습니다**.

```kotlin
override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    setContentView(R.layout.activity_single_network)
    setupUI()
    setupViewModel()
    setupObserver()
}

private fun setupViewModel() {
    viewModel = ViewModelProvider(
        this,
        ViewModelFactory(
            ApiHelperImpl(RetrofitBuilder.apiService),
            DatabaseHelperImpl(DatabaseBuilder.getInstance(applicationContext))
        )
    )[SingleNetworkViewModel::class.java]
}

private fun setupObserver() {
    viewModel.getUsers().observe(this) {
        when (it.status) {
            Status.SUCCESS -> { progressBar.visibility = View.GONE; it.data?.let(adapter::addData); recyclerView.visibility = View.VISIBLE }
            Status.LOADING -> { progressBar.visibility = View.VISIBLE; recyclerView.visibility = View.GONE }
            Status.ERROR   -> { progressBar.visibility = View.GONE; Toast.makeText(this, it.message, Toast.LENGTH_LONG).show() }
        }
    }
}
```
어댑터에서 원래 틀렸던 부분도 고칩니다.
```kotlin
val textViewUserEmail = itemView.findViewById<TextView>(R.id.textViewUserEmail)   // 원래 textViewUserName
fun addData(list: List<ApiUser>) { users.addAll(list); notifyDataSetChanged() }   // 원래 notify 없음
```
⚠ `SingleNetworkViewModel(...)`로 직접 만들면 매번 새 인스턴스가 생겨 재생성할 때 상태가 사라집니다. 원래 `MainActivity`에 있던 `SingleNetworkActivity()` 직접 생성도 같은 종류의 실수라서 지웠습니다.

✅ **확인**: "Single Network Call"을 누르면 목록이 나옵니다. 이름 아래에 **이메일**이 나옵니다.

### Step 7. 가짜 의존성으로 ViewModel 테스트
📁 `app/src/test/java/com/gnoam/viewmodelfactory/SingleNetworkViewModelTest.kt`

1. `InstantTaskExecutorRule`: LiveData를 JVM에서 동작하게 합니다.
2. `Dispatchers.setMain(UnconfinedTestDispatcher())`: `viewModelScope`가 쓰는 Main을 교체합니다.
3. `FakeApiHelper`, `FakeDbHelper`를 생성자에 넣습니다. **Retrofit과 Room 없이** 테스트할 수 있다는 것이 생성자 주입의 이점입니다.

```kotlin
@Test fun `성공하면 SUCCESS 와 데이터를 전달한다`() {
    val vm = SingleNetworkViewModel(FakeApiHelper(flowOf(users)), FakeDbHelper)
    assertEquals(Status.SUCCESS, vm.getUsers().value!!.status)
}
@Test fun `예외가 나면 ERROR 로 바꿔 전달한다`() {
    val vm = SingleNetworkViewModel(FakeApiHelper(flow { throw RuntimeException("boom") }), FakeDbHelper)
    assertEquals(Status.ERROR, vm.getUsers().value!!.status)
}
@Test(expected = IllegalArgumentException::class)
fun `Factory 는 모르는 ViewModel 클래스를 거부한다`() {
    ViewModelFactory(FakeApiHelper(emptyFlow()), FakeDbHelper).create(UnknownViewModel::class.java)
}
```

### Step 8. 실행하고 ViewModel 유지 확인
```bash
cd 04-ViewModel-Factory && ./gradlew installDebug testDebugUnitTest
```
목록 화면을 띄운 상태에서 다크 모드를 켜면 구성 변경으로 Activity가 다시 만들어집니다.
```bash
adb shell cmd uimode night yes
```
```bash
adb logcat -s SingleNetworkViewModel
```
✅ **확인**: Activity는 다시 만들어지지만(WindowManager 로그에 relaunch가 찍힘) `fetchUsers` 로그는 **처음 한 번만** 찍힙니다. 목록도 바로 그대로 보입니다(맨 위 세 번째 스크린샷).

## 4. 실행 결과

2026-12-13 API 34 에뮬레이터에서 직접 확인했습니다.

| 동작 | 결과 |
|---|---|
| "Single Network Call" 클릭 | mock API 사용자 목록 표시(예: `Roman / rpenburton0@yellowbook.com`). 이름과 이메일이 각각 제자리에 나옴 |
| 다크 모드 전환으로 Activity 재생성 | WindowManager에 `SingleNetworkActivity` relaunch가 기록됨. `fetchUsers` 로그는 1번뿐(같은 ViewModel). 목록 유지 |
| 수정 전 버전 | 버튼을 누르면 `ActivityNotFoundException: Unable to find explicit activity class …SingleNetworkActivity` 크래시 |

단위 테스트: `SingleNetworkViewModelTest` 3개 통과.

**확인하지 못한 것**: `LOADING` 상태(ProgressBar)는 응답이 너무 빨라 화면에 잡히지 않았습니다.

## 5. 이슈 사항 / 함정 (원래 코드에서 고친 것)

직접 재현한 것은 `ActivityNotFoundException`과 `Log not mocked` 두 가지입니다. 나머지는 원래 코드를 읽고 고친 것으로, 오류 메시지는 라이브러리의 알려진 동작이고 직접 띄워 보지는 않았습니다. 고친 뒤의 동작은 §4에서 확인했습니다.

| 증상 | 원인 | 해결 |
|---|---|---|
| 버튼을 누르면 크래시 `ActivityNotFoundException` | Manifest에 `SingleNetworkActivity` 선언 없음 | `<activity>` 추가 |
| 네트워크 실패 | `INTERNET` 권한 없음 | `<uses-permission>` 추가 |
| 목록이 안 나옴 | `setupUI()`를 호출하지 않음, observer가 비어 있음, `addData` 뒤 notify 없음 | 호출, 구현, `notifyDataSetChanged()` |
| 이메일 칸에 이름이 나옴 | 어댑터가 `textViewUserName`을 두 번 찾음 | ID 수정 |
| `Room.databaseBuilder().build()`에서 `Cannot find implementation for AppDatabase` | room-compiler 없음 → `_Impl` 미생성 | KSP + `ksp(room.compiler)` |
| Room 쿼리에서 `Cannot access database on the main thread` | 동기 DAO를 메인에서 collect하는 `flow{}`에서 호출 | `flowOn(Dispatchers.IO)` |
| 드물게 DB 인스턴스가 두 개 생김 | `@Volatile`과 락 안쪽 재확인이 없는 double-checked locking | 둘 다 추가 |
| JVM 테스트에서 `Method d in android.util.Log not mocked` | ViewModel의 `Log.d` | `unitTests.isReturnDefaultValues = true` |

## 6. 면접 포인트

- **Q. ViewModel은 어떻게 구성 변경을 넘어 살아남나요?**
  `ComponentActivity`가 구성 변경 때 `ViewModelStore`를 non-configuration instance로 새 Activity에 넘겨줍니다. 그래서 같은 키로 요청하면 같은 ViewModel이 나옵니다. `isChangingConfigurations`가 false인 진짜 종료에서만 `clear()`됩니다.
  - 꼬리 질문: 프로세스가 죽으면요? ViewModel도 사라집니다. 복원하려면 `SavedStateHandle`이 필요합니다.
- **Q. 왜 Factory가 필요한가요?** 기본 Factory는 인자 없는 생성자만 부릅니다. 의존성을 생성자로 받으면(테스트 가능성) 생성 방법을 알려줘야 합니다. Hilt는 이것을 자동으로 해 줍니다.
- **Q. ViewModel에 Activity Context를 넘기면?** ViewModel이 Activity보다 오래 살아 **누수**가 생깁니다. `applicationContext`나 `AndroidViewModel`을 씁니다.

## 7. 참고
- [ViewModel overview](https://developer.android.com/topic/libraries/architecture/viewmodel)
- [Create ViewModels with dependencies](https://developer.android.com/topic/libraries/architecture/viewmodel/viewmodel-factories)
- [Room — Setup (KSP)](https://developer.android.com/training/data-storage/room#setup)
