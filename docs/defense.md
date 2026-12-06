# Susținere – Fitness Hub

Fișa pentru susținerea orală (TODO E5). Pentru fiecare criteriu din `proiect-final.pdf`: ce să spui și ce fișier să deschizi.
Apoi cele trei întrebări din checklist (stare, apeluri async, persistență) urmărite pe un exemplu real, și un glosar cu fiecare adnotare și clasă din proiect.

Prescurtări pentru căi:
- `app/` = [app/src/main/java/ro/fitnesshub/](../app/src/main/java/ro/fitnesshub/)
- `server/` = [server/src/main/kotlin/ro/fitnesshub/server/](../server/src/main/kotlin/ro/fitnesshub/server/)
- `shared/` = [shared/src/main/kotlin/ro/fitnesshub/](../shared/src/main/kotlin/ro/fitnesshub/) (cod folosit și de aplicație, și de server)

---

## 0. Pornirea demo-ului (înainte să intri)

```bash
./gradlew :server:run
```

```bash
adb reverse tcp:8080 tcp:8080
```

1. Serverul e gata când scrie `Responding at http://127.0.0.1:8080`. Verifici cu `curl http://localhost:8080/health`.
2. `adb reverse` face ca `localhost:8080` de pe telefon să ajungă la serverul de pe laptop, prin cablu. `10.0.2.2` nu se folosește: Android 17 îl blochează pentru aplicații.
3. În aplicație: Settings → **Test server connection** trebuie să spună că serverul răspunde și că ești logat.
4. Dacă ai repornit serverul, repornește și aplicația (conexiunile vechi prin `adb reverse` rămân deschise).

Ordinea demo-ului (aprox. 5 minute):
1. Today (date de la ceas prin Health Connect).
2. Workout → zi de antrenament → **Start** → set → editezi setul → Finish.
3. Workout → **Stats**: cifrele vin de la server; schimbi obiectivul săptămânal.
4. Coach → „What will be sent” → o întrebare.
5. Mod avion: bannerul offline, aplicația merge mai departe.
6. Rotire pe un ecran cu dialog deschis.
7. Settings → Sign out → ajungi la Login și Back închide aplicația.

---

## 1. Criteriu → fișiere

### C1. UI/UX & design (1 p)

- **Material 3** peste tot, cu o temă proprie **dark** (stil aplicații de sală: fundal aproape negru, carduri puțin mai deschise, un singur accent albastru, verde pentru seturile făcute): `app/ui/theme/Theme.kt`. Culorile pe care Material 3 nu le are (rândul de set făcut, recordurile) sunt în `ExtraColors`, citite cu `FitnessHubTheme.extra`.
- Exercițiile au **poze** (`app/gym/ExerciseImages.kt`, fișierele în `res/drawable-nodpi/ex_*.webp`, din free-exercise-db, domeniu public), afișate rotund de `app/ui/common/ExerciseThumbnail.kt`; exercițiile fără poză arată inițiala.
- Ecranul de antrenament e un **tabel de seturi** (SET / PREVIOUS / KG / REPS / ✓): setul următor e precompletat, ✓ îl salvează, rândurile făcute devin verzi.
- **Responsive**: pe ecran lat (tabletă, telefon în landscape) tab-urile trec într-un `NavigationRail` lateral, altfel `NavigationBar` jos. Decizia e în `app/ui/navigation/AppNavHost.kt` (`BoxWithConstraints`).
- **Stări explicite**: loading (indicator), empty (text „nimic încă”), error (card cu „Try again”). Exemplu complet: `app/ui/stats/WeeklyStatsScreen.kt` (toate cinci: loading, gol, eroare, offline cu date vechi, nelogat).
- Componente comune ca să arate la fel peste tot: `app/ui/common/CommonComponents.kt` (`InfoCard`), `app/ui/common/Charts.kt`.

### C2. Stabilitate & erori (1 p)

- Testul de crash-uri (rotire pe fiecare ecran, offline, date invalide), cu rezultate: [docs/crash-test.md](crash-test.md).
- **Rotire**: starea e în ViewModel (supraviețuiește rotirii) sau în `rememberSaveable` (câmpuri de text, dialoguri).
- **Fără internet**: niciun apel la server nu aruncă excepții spre UI. Toate devin `ApiResult.Failure(ApiError.Offline)` în `app/data/remote/FitnessApi.kt` (funcția `call`); tipurile de erori sunt în `app/data/remote/ApiResult.kt`; textul pentru utilizator în `app/ui/common/ApiMessages.kt`. Banner offline: `app/ui/common/SyncBannerView.kt`.
- **Validare input**: seturi (greutate 0–1000 kg, repetări 1–100) în `app/gym/WorkoutFormat.kt` (`parseSet`); email / parolă în `app/data/auth/AuthValidation.kt`; obiectiv săptămânal (1–14) în `app/ui/stats/WeeklyStatsViewModel.kt`. Serverul validează din nou: `server/Validation.kt` (răspunde 400 cu lista de greșeli).
- **Feedback vizual**: `Snackbar` (mesajele trec prin `UiMessage`), `AlertDialog` de confirmare la ștergeri, `supportingText` roșu sub câmpuri.
- **Null-safety**: fără `!!` în UI; valori lipsă afișate ca „–”.

### C3. Arhitectură MVVM + UDF (1 p)

- Fiecare ecran = `XScreen.kt` (doar UI) + `XViewModel.kt` (stare + logică), de ex. `app/ui/workout/ActiveWorkoutScreen.kt` + `ActiveWorkoutViewModel.kt`.
- Sub ViewModel: **repository-uri** (`app/data/GymRepository.kt`, `HealthRepository.kt`, `CoachRepository.kt`, `AuthRepository.kt`) → surse de date (Room, Health Connect, server, Firebase).
- **View pasiv**: ecranul primește `state` și trimite evenimente prin funcții (`viewModel.logSet()`); nu știe de baza de date, de server sau de navigație.
- **UDF**: în ViewModel, `private val _state = MutableStateFlow(...)` (se poate modifica doar aici) și `val state: StateFlow<...>` public, doar pentru citit. Starea e o `data class` imutabilă; se schimbă doar cu `_state.update { it.copy(...) }`.
- **Evenimente one-shot prin stare**: de ex. `startedSessionId` în `WorkoutHomeViewModel` sau `message` + `messageShown()`. Ecranul reacționează în `LaunchedEffect` și apoi anunță ViewModel-ul că a consumat evenimentul.
- **Dependențe** fără bibliotecă de DI: `AppContainer` din `app/FitnessHubApp.kt` creează obiectele o singură dată (`by lazy`); fiecare ViewModel are un `Factory` care le ia de acolo.

### C4. Navigație type-safe & back stack (1 p)

- **Rute type-safe**: fiecare ecran e o clasă `@Serializable` în `app/ui/navigation/Routes.kt` (de ex. `SessionRoute(val sessionId: Long)`). Nu există rute text de tipul `"session/{id}"`.
- **Argumente**: se trimit ca obiect (`navigate(SessionRoute(id))`); ViewModel-ul le citește cu `savedStateHandle.toRoute<SessionRoute>()` (`ActiveWorkoutViewModel`, `TemplateEditorViewModel`, `ExerciseProgressViewModel`, `ResetPasswordViewModel`).
- 15 ecrane, grupate în grafuri pe tab-uri (`TodayGraph`, `WorkoutGraph`, `CoachGraph`, `SettingsGraph`, `AuthGraph`).
- **Back stack** (toate în `app/ui/navigation/AppNavHost.kt`):
  - `navigateToTab`: `popUpTo(start) { saveState = true }`, `launchSingleTop`, `restoreState`, deci nicio dublură când schimbi tab-ul și revii unde erai;
  - `onTabClick`: tab-ul pe care ești deja → înapoi la primul lui ecran;
  - `navigateOrReturn`: dacă ecranul e deja în stivă, te întoarce la el în loc să-l adauge din nou (antrenament → progres → același antrenament);
  - **Login**: `leaveAuth` face `popUpTo<AuthGraph> { inclusive = true }`, deci Back după logare nu te mai duce la Login;
  - **Logout**: `showSignInAfterSignOut` golește toată stiva (`popUpTo(graph.id) { inclusive = true }` + `clearBackStack` pe fiecare tab).
- **ViewModel-ul nu depinde de NavController**: ecranele primesc callback-uri (`onOpenSession`, `onBack`), iar `AppNavHost` decide unde se navighează.

### C5. Persistență locală Room (1 p)

- Baza de date: `app/data/db/AppDatabase.kt`, versiunea 5, cu **migrații automate** (`AutoMigration`) ca să nu se piardă datele la update.
- Tabele (`@Entity`): `app/data/db/GymEntities.kt` (exercise, workout_template, template_exercise, workout_session, session_exercise, set_entry, pending_deletion) și `app/data/db/HealthEntities.kt` (daily_summary, stress_day).
- **CRUD complet**:
  - zile de antrenament: create / read / update / delete (`GymDao.saveTemplate`, `observeTemplates`, `deleteTemplate`);
  - seturi: create (`logSet`), read (`observeSets`), update (`updateSet`, dialogul „Edit set”), delete (`deleteSet`).
- **Reactiv**: query-urile de citire întorc `Flow<...>` (`GymDao.observeTemplates()`, `observeActiveSession()`, …). Room trimite automat o valoare nouă la orice schimbare în tabel, iar ViewModel-ul o transformă în `StateFlow` cu `stateIn` (exemplu: `WorkoutHomeViewModel`, `combine` din trei Flow-uri).

### C6. Backend propriu Ktor (1.5 p)

- Pornire: `server/Application.kt` (`embeddedServer(Netty, port = 8080)`), configurare în `Application.module()`.
- Plugin-uri: `server/Plugins.kt` (JSON, validare, logging, erori), `server/Auth.kt` (JWT Firebase).
- Bază de date pe server: **Exposed + H2** (fișier), tabelele în `server/db/Tables.kt`, câte un repository pe tabel în `server/db/`.
- Rute (`server/routes/`), toate sub `/api` și doar cu token valid:

  | Metodă | Rută | Ce face |
  |---|---|---|
  | GET | `/health` | serverul și baza de date răspund (fără login) |
  | GET, PUT | `/api/profile` | profilul utilizatorului (obiectiv săptămânal) |
  | GET, POST | `/api/templates` | lista / creare zi de antrenament |
  | GET, PUT, DELETE | `/api/templates/{id}` | o zi de antrenament |
  | GET, POST | `/api/workouts` | antrenamente (`?since=`) / încărcare antrenament |
  | DELETE | `/api/workouts/{id}` | șterge un antrenament |
  | GET | `/api/stats/weekly?weeks=&tz=` | statistici calculate pe server |
  | POST | `/api/coach/analyze` | detector de platou + Gemini |

- **Logică business pe server** (nu doar salvare):
  - `server/stats/WeeklyStats.kt`: volum pe mușchi, antrenamente pe săptămână față de obiectiv, recorduri (1RM Epley);
  - `shared/coach/PlateauDetector.kt`: reguli care găsesc exercițiile blocate și cauze posibile;
  - `server/coach/GeminiCoach.kt`: cere explicația de la Gemini, cu cheia din variabila de mediu `GEMINI_API_KEY`;
  - regulile și mesajul pentru Gemini sunt în `shared/coach/CoachPrompt.kt`, folosit și de server, și de aplicație.
- **Aplicația le folosește**: sincronizarea (templates + workouts), ecranul Stats (stats + profile), Coach (analyze), Settings (health + profile).
- Erori JSON uniforme (400 / 401 / 404 / 502) prin `StatusPages` în `server/Plugins.kt`.
- Teste: `server/src/test/` cu `testApplication`, câte un fișier pe rută (`StatsRoutesTest`, `ProfileRoutesTest`, …).

### C7. Autentificare Firebase (1 p)

- Aplicația: `app/data/auth/AuthRepository.kt` e singura clasă care vorbește cu Firebase Auth (email + parolă: sign in, register, reset parolă, sign out). Ecranele: `app/ui/auth/`.
- **Serverul verifică token-ul** (`server/Auth.kt`): `install(Authentication) { jwt(...) }`. Token-ul de la Firebase e un JWT semnat de Google; serverul verifică:
  - semnătura, cu cheile publice Google (`JwkProviderBuilder`);
  - emitentul `https://securetoken.google.com/<proiect>`;
  - audiența (id-ul proiectului);
  - expirarea.
- `sub` din token = uid-ul Firebase; fiecare rând din baza serverului are `user_id`, deci **fiecare vede doar datele lui** (`call.currentUser()`).
- Fără cont aplicația merge complet local; contul doar adaugă sincronizarea și serverul.

### C8. Client REST (1.5 p)

- `app/data/remote/FitnessApi.kt`: **Ktor Client** (motor OkHttp) cu `ContentNegotiation` + kotlinx.serialization (JSON ↔ clase din `shared/api/`).
- **Token**: fiecare cerere `/api` are `Authorization: Bearer <token Firebase>` (`bearerAuth`). La 401 cere un token nou și reîncearcă o dată.
- **Fire de execuție**: `call()` rulează în `withContext(Dispatchers.IO)`; funcțiile sunt `suspend` și se cheamă din `viewModelScope.launch` sau dintr-un `CoroutineWorker`. Nimic de rețea pe main thread.
- **Erori tipizate**: `ApiResult.Success` / `ApiResult.Failure(ApiError)`; nimic nu aruncă spre UI.
- Adresa serverului: `server.url` din `local.properties` → `BuildConfig.SERVER_URL` (`app/build.gradle.kts`), nimic hardcodat.
- **Sincronizare**: `app/sync/ServerSync.kt` (urcă ce e nou, aplică ștergerile, descarcă ce s-a schimbat) rulată de `app/sync/ServerSyncWorker.kt` cu WorkManager: doar cu rețea (`NetworkType.CONNECTED`), retry cu backoff exponențial.
- Același tip de date pe ambele părți: `shared/api/ApiModels.kt` e compilat și în aplicație, și în server.

### C9. Funcționalitate avansată (1 p)

- **Health Connect**: date reale de la ceas (pași, puls, somn, calorii) și scrierea antrenamentelor înapoi. Fișiere: `app/data/health/HealthConnectSource.kt`, permisiunile în `HealthPermissions.kt`.
  - Totalul pe zi îl cere de la Health Connect (`aggregate`). Dacă vine gol (aplicația sursă, de ex. Gadgetbridge, nu e în lista de prioritate a Health Connect), adună singură înregistrările pe minut, dintr-o singură aplicație ca să nu numere de două ori: `app/data/health/RawTotals.kt` (testat în `RawTotalsTest`).
  - La prima pornire încarcă ultimele 8 săptămâni (`HealthSync.loadHistoryIfNeeded`); datele mai vechi de 30 de zile cer permisiunea „Past data” (`READ_HEALTH_DATA_HISTORY`).
- **WorkManager** (exemplu dat în barem): citire Health Connect în fundal la 3 ore (`app/sync/SyncWorker.kt`) și sincronizare cu serverul (`ServerSyncWorker.kt`), cu constrângeri și retry.
- În plus: AI coach cu Gemini prin serverul propriu, cu previzualizarea datelor trimise; import din exportul HUAWEI Health.
- Când serverul nu răspunde, Coach-ul cere explicația direct prin **Firebase AI Logic** (`app/data/coach/FirebaseCoachAi.kt`): fără cheie API în aplicație, Firebase folosește proiectul aplicației. `CoachRepository.ask` încearcă întâi serverul, apoi Firebase, iar la final arată doar concluziile detectorului.

---

## 2. Cele trei întrebări din checklist, pe un exemplu: „Log set”

Urmărești un set de la buton până pe server.

1. **UI** – `app/ui/workout/ActiveWorkoutScreen.kt`: butonul „Log set” cheamă `viewModel.logSet(...)`. Ecranul nu face altceva.
2. **Unde e starea** – `app/ui/workout/ActiveWorkoutViewModel.kt`: `ActiveWorkoutUiState` (data class) în `MutableStateFlow`, expusă ca `StateFlow`. Ecranul o citește cu `collectAsStateWithLifecycle()`.
3. **Validare** – `WorkoutFormat.parseSet` întoarce fie setul, fie o eroare. Eroarea intră în stare și apare ca Snackbar.
4. **Apel async** – `viewModelScope.launch { repository.logSet(...) }`. Coroutina se oprește singură când ViewModel-ul e distrus.
5. **Persistență** – `GymRepository.logSet` → `GymDao.logSet` (`@Transaction`: calculează numărul setului, apoi `insertSet`, care e `@Insert`). Funcțiile sunt `suspend`; Room le rulează pe un fir de fundal.
6. **Reactivitate** – `GymDao.observeSets(sessionId)` e un `Flow`; după insert, Room emite lista nouă, ViewModel-ul își actualizează starea, iar Compose redesenează lista. Nimeni nu „reîmprospătează” manual.
7. **Server** – la Finish, `GymRepository` cere o sincronizare (`ServerSyncWorker.syncSoon`). Worker-ul pornește când e rețea și cheamă `FitnessApi.uploadWorkout` (`POST /api/workouts`, pe `Dispatchers.IO`).
8. **Pe server** – `server/routes/WorkoutRoutes.kt` → `call.receive<WorkoutRequest>()` (validat de `RequestValidation`) → `WorkoutRepository` → Exposed, în `AppDatabase.query { }` (`withContext(Dispatchers.IO)` + `suspendTransaction`).

Pe scurt:
- **starea** stă în ViewModel-uri (`StateFlow`);
- **apelurile async** sunt `suspend` + `viewModelScope` / `CoroutineWorker`, rețeaua pe `Dispatchers.IO`;
- **persistența** e Room (local) + Exposed/H2 (server), legate de sincronizare.

---

## 3. Fără secrete în cod

| Ce | Unde stă | În git? |
|---|---|---|
| Adresa serverului | `local.properties` → `server.url` → `BuildConfig.SERVER_URL` | nu |
| Configurația Firebase | `app/google-services.json` | nu (`.gitignore`) |
| Id-ul proiectului Firebase pentru server | `local.properties` → `firebase.projectId` → variabila `FIREBASE_PROJECT_ID` | nu |
| Cheia Gemini | `.env` → variabila `GEMINI_API_KEY`, citită doar de server | nu |
| Parole | doar la Firebase; aplicația nu le salvează | – |

Aplicația nu are nicio cheie AI: întrebările trec prin serverul nostru, care are cheia.

---

## 4. Glosar: adnotări și clase

### Kotlin / coroutine

| Ce | Ce face | Exemplu |
|---|---|---|
| `data class` | clasă de date; `copy()` face o versiune nouă cu câteva câmpuri schimbate (stare imutabilă) | `ActiveWorkoutUiState` |
| `sealed interface` | o listă închisă de variante; `when` le verifică pe toate | `ApiResult`, `ApiError` |
| `object` | o singură instanță (singleton) | `WorkoutFormat`, `WeeklyStats` |
| `suspend fun` | funcție care poate aștepta (rețea, DB) fără să blocheze firul | `FitnessApi.weeklyStats` |
| `viewModelScope.launch` | pornește o coroutină legată de ViewModel; se anulează când ecranul dispare de tot | toate ViewModel-urile |
| `withContext(Dispatchers.IO)` | mută lucrul pe fire pentru I/O (rețea, fișiere, JDBC) | `FitnessApi.call`, `AppDatabase.query` pe server |
| `Flow` | flux de valori în timp (de ex. rezultatele unui query la fiecare schimbare) | `GymDao.observeTemplates()` |
| `MutableStateFlow` / `StateFlow` | flux care ține ultima valoare; ViewModel-ul scrie, UI-ul citește | `_state` / `state` |
| `stateIn(...)`, `SharingStarted.WhileSubscribed(5000)` | transformă un Flow în StateFlow; rămâne activ 5 s după ce ecranul nu-l mai ascultă (rotirea nu repornește query-ul) | `WorkoutHomeViewModel` |
| `combine` | unește mai multe Flow-uri într-o singură stare | `WorkoutHomeViewModel` |
| `callbackFlow` | transformă un listener (callback) în Flow | `AuthRepository.currentUser` |
| `by lazy` | creează obiectul la prima folosire | `AppContainer` |
| `@Suppress("...")` | ascunde un avertisment al compilatorului, acolo unde e sigur | `FitnessApi`, `Haptics` |

### Jetpack Compose

| Ce | Ce face |
|---|---|
| `@Composable` | funcție care descrie UI; Compose o recheamă când se schimbă starea pe care o citește |
| `@OptIn(ExperimentalMaterial3Api::class)` | confirmă folosirea unui API Material 3 marcat experimental (de ex. `TopAppBar`) |
| `@StringRes` / `@param:StringRes` | parametrul e id-ul unui text din `strings.xml`, nu un număr oarecare |
| `remember` / `rememberSaveable` | păstrează o valoare între recompuneri; `Saveable` și peste rotire |
| `LaunchedEffect(key)` | rulează o coroutină când apare ecranul sau se schimbă `key`; folosit pentru evenimente one-shot (navigare, snackbar) |
| `collectAsStateWithLifecycle()` | citește un `StateFlow` doar cât ecranul e vizibil |
| `Scaffold`, `TopAppBar`, `SnackbarHost` | scheletul Material 3 al unui ecran |
| `LocalLocale`, `LocalResources` | limba și resursele curente, citite astfel încât UI-ul se actualizează dacă se schimbă |
| `MaterialTheme`, `darkColorScheme(...)` | culorile, formele și tipografia aplicației; schema e fixă (dark), aceeași pe orice telefon |
| `CompositionLocalProvider`, `staticCompositionLocalOf` | dau mai departe în tot arborele UI o valoare (aici `ExtraColors`) fără s-o treci ca parametru |
| `BasicTextField` + `decorationBox` | câmp de text fără stilul Material, cu aspect propriu (căsuțele KG / REPS din tabel) |
| `painterResource(R.drawable...)` | încarcă o imagine din resursele aplicației (pozele exercițiilor) |

### Room

| Ce | Ce face |
|---|---|
| `@Database(entities, version, autoMigrations)` | baza de date: ce tabele are și ce versiune |
| `@Entity(tableName, indices, foreignKeys)` | o clasă = un tabel; `Index(unique = true)` = fără nume duplicate |
| `@PrimaryKey(autoGenerate = true)` | cheia primară, generată de SQLite |
| `@ColumnInfo(defaultValue = ...)` | detalii despre coloană (valoare implicită pentru migrații) |
| `@Dao` | interfața/clasa cu query-urile; Room scrie codul |
| `@Query("SELECT ...")` | SQL verificat la compilare; dacă întoarce `Flow`, e reactiv |
| `@Insert` / `@Upsert` | inserare / inserare-sau-actualizare |
| `@Transaction` | mai multe operații ca una singură (toate sau niciuna) |
| `@Embedded` | pune câmpurile altei clase direct în rezultat (rânduri cu JOIN) |
| `AutoMigration`, `AutoMigrationSpec` | Room generează migrația între versiuni; `Spec` când trebuie spus ce s-a redenumit/șters |

### Navigation Compose

| Ce | Ce face |
|---|---|
| `@Serializable` pe rută | ruta e o clasă; argumentele ei sunt câmpuri cu tipuri verificate la compilare |
| `NavHost`, `navigation<Graph>`, `composable<Route>` | graful: ce ecran corespunde fiecărei rute |
| `navigate(Route(...))` | deschide un ecran cu argumente |
| `toRoute<Route>()` | citește argumentele (din `SavedStateHandle` în ViewModel) |
| `popUpTo(...) { inclusive; saveState }` | scoate ecrane din stivă înainte de navigare |
| `launchSingleTop` | nu pune același ecran de două ori în vârful stivei |
| `restoreState` | la întoarcerea pe un tab, revine unde erai |
| `SavedStateHandle` | starea salvată a ecranului; supraviețuiește și când procesul e omorât |

### Lifecycle / ViewModel

| Ce | Ce face |
|---|---|
| `ViewModel` | ține starea ecranului peste rotiri |
| `viewModelFactory { initializer { ... } }` | spune cum se construiește ViewModel-ul (cu dependențele din `AppContainer`) |
| `APPLICATION_KEY` | ia obiectul `Application` (deci `AppContainer`) în factory |

### WorkManager

| Ce | Ce face |
|---|---|
| `CoroutineWorker` | lucru în fundal scris cu coroutine (`doWork` e `suspend`) |
| `Constraints` (`NetworkType.CONNECTED`, baterie) | rulează doar când condițiile sunt îndeplinite |
| `OneTimeWorkRequest` / `PeriodicWorkRequest` | o dată / periodic (minim 15 min) |
| `enqueueUniqueWork` + `ExistingWorkPolicy` | nu pornește două sincronizări identice |
| `setBackoffCriteria(EXPONENTIAL, ...)`, `Result.retry()` | reîncearcă mai târziu, cu pauze tot mai mari |

### Ktor Server

| Ce | Ce face |
|---|---|
| `embeddedServer(Netty, port)` | pornește serverul HTTP |
| `Application.module()` | funcția care configurează serverul; testele o refolosesc |
| `install(ContentNegotiation) { json() }` | JSON ↔ clase Kotlin automat |
| `install(RequestValidation)` | verifică body-ul înainte să ajungă în rută → 400 |
| `install(StatusPages)` | transformă excepțiile în răspunsuri JSON cu status corect |
| `install(CallLogging)` | loghează metoda, calea și statusul (fără date) |
| `install(Authentication) { jwt { verifier; validate } }` | cum se verifică token-ul |
| `authenticate("firebase") { ... }` | rutele dinăuntru cer token valid, altfel 401 |
| `routing`, `route`, `get/post/put/delete` | definirea rutelor |
| `call.receive<T>()` / `call.respond(...)` | citește body-ul JSON / trimite răspunsul |
| `JWTPrincipal`, `subject` | utilizatorul din token (uid-ul Firebase) |
| `testApplication { }` | pornește serverul în memorie pentru teste |

### Exposed (baza de date a serverului)

| Ce | Ce face |
|---|---|
| `object Users : Table("users")` | un tabel; fiecare `val` e o coloană |
| `reference(..., onDelete = CASCADE)` | cheie străină; ștergi utilizatorul → se șterg și datele lui |
| `suspendTransaction { }` | rulează query-urile într-o tranzacție, din coroutine |
| `selectAll().where { }`, `insert`, `upsert`, `deleteWhere` | DSL-ul de SQL |

### Ktor Client & kotlinx.serialization

| Ce | Ce face |
|---|---|
| `@Serializable` pe clasele din `shared/api/` | pot fi transformate în/din JSON |
| `HttpClient(OkHttp) { install(ContentNegotiation); install(HttpTimeout); defaultRequest }` | clientul HTTP: JSON, timeout-uri, adresa de bază |
| `expectSuccess = false` | statusurile de eroare nu aruncă excepții; le transformăm noi în `ApiError` |
| `bearerAuth(token)` | pune header-ul `Authorization: Bearer ...` |
| `ignoreUnknownKeys = true` | un server mai nou poate adăuga câmpuri fără să strice aplicația |

### Firebase & Health Connect

| Ce | Ce face |
|---|---|
| `FirebaseAuth` | sign in / register / reset / sign out |
| ID token (`getIdToken`) | JWT de scurtă durată pe care îl verifică serverul |
| `AuthStateListener` | anunță logarea/delogarea; devine `Flow` prin `callbackFlow` |
| `HealthConnectClient` | citește/scrie date de sănătate, doar pentru tipurile permise de utilizator |

---

## 5. Întrebări probabile

- **De ce `StateFlow` și nu `mutableStateOf` în ViewModel?** `StateFlow` e Kotlin pur, nu depinde de Compose și se testează ușor. Compose îl citește cu `collectAsStateWithLifecycle`.
- **Ce se întâmplă la rotire?** Activity-ul e recreat, ViewModel-ul nu; ecranul citește aceeași stare. Ce e doar în UI (text scris, dialog deschis) e în `rememberSaveable`.
- **Unde rulează un query Room?** Funcțiile `suspend` și `Flow` din DAO rulează pe fire de fundal ale Room; pe main thread Room ar arunca excepție.
- **De ce `Dispatchers.IO` dacă Ktor Client e deja asincron?** Ca regulă clară: tot ce ține de rețea, inclusiv citirea token-ului și transformarea JSON, iese de pe main thread într-un singur loc.
- **Cum știe serverul cine sunt?** Din token: semnătura Google dovedește că e emis de Firebase pentru proiectul nostru; `sub` e uid-ul. Nu există parole pe server.
- **Ce face serverul în plus față de o bază de date?** Statistici săptămânale, recorduri, detectorul de platou și apelul la Gemini cu cheia ținută doar pe server; plus validare și erori uniforme.
- **De ce `popUpTo<AuthGraph> { inclusive = true }`?** Ca Back după logare să nu te ducă înapoi la ecranul de login.
- **Ce e „funcționalitatea avansată”?** Health Connect (date de la ceas) și WorkManager (citire + sincronizare în fundal, cu constrângeri și retry). Nu s-au făcut la laborator.
