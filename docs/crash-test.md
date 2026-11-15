# Crash test (TODO E3, criteriul C2)

Listă de verificat înainte de susținere: rotire pe fiecare ecran, mod avion / server oprit, date invalide.
După fiecare pas: aplicația nu se închide, iar `adb logcat -d -b crash` e gol.

Ultima rulare: **15 nov 2026**, emulator `Medium_Phone_API_37.0`, build debug. Rezultat: **0 crash-uri**.

## Cum se rulează

```bash
adb logcat -c -b all
# rotire fără senzor: 1 = landscape, 0 = portrait
adb shell settings put system accelerometer_rotation 0
adb shell settings put system user_rotation 1
adb shell settings put system user_rotation 0
# offline: mod avion + închis tunelul spre server (altfel serverul rămâne accesibil prin USB)
adb shell cmd connectivity airplane-mode enable
adb reverse --remove tcp:8080
# la final
adb shell cmd connectivity airplane-mode disable
adb reverse tcp:8080 tcp:8080
adb logcat -d -b crash
```

## 1. Rotire (landscape → portrait) pe fiecare ecran

Se verifică și că nu se pierde ce era scris / deschis (stare în ViewModel sau `rememberSaveable`).

| Ecran | Ce s-a verificat | Rezultat |
|---|---|---|
| Today | carduri, rail de navigație în landscape | ✅ |
| Workout (home) | zile de antrenament, antrenamente recente | ✅ |
| Exercises (bibliotecă) | listă + dialogul „New exercise” deschis, cu text scris | ✅ textul rămâne |
| Template editor (Push A) | nume, zile, exerciții | ✅ |
| Active workout | câmpuri kg/reps completate, timer de pauză pornit | ✅ timerul continuă |
| Active workout → „Edit set” | dialog deschis | ✅ |
| Active workout → „Discard workout” | dialog de confirmare deschis | ✅ |
| Exercise progress | grafice 1RM și volum | ✅ |
| Coach | răspuns afișat (inclusiv cel offline) | ✅ răspunsul rămâne |
| Coach → „What will be sent” | rezumat | ✅ |
| Settings, Privacy policy, Debug log | text lung, scroll | ✅ |
| Login / Register / Reset parolă | verificat în cod: câmpurile și erorile sunt în `StateFlow` din ViewModel, vizibilitatea parolei în `rememberSaveable` | ✅ (nu s-a testat live, ar fi cerut delogarea) |

## 2. Fără internet / server oprit

| Acțiune | Ce apare | Rezultat |
|---|---|---|
| Orice ecran | banner „You're offline. Everything still works…” | ✅ dispare când revine rețeaua |
| Settings → Test server connection | „Can't reach the server. Check the connection and that the server is running.” | ✅ |
| Today → Refresh | datele din Health Connect se încarcă normal | ✅ |
| Coach → întrebare rapidă | „Can't reach the server right now…” + concluziile detectorului de pe telefon + „Try again” | ✅ |
| Antrenament nou, set, ștergere | merg normal (Room), se sincronizează mai târziu | ✅ |
| Debug log | `Request failed: Offline (ConnectException)`, fără crash | ✅ |
| Login fără rețea | verificat în cod: `AuthError.Network` → mesaj sub formular | ✅ |

## 3. Date invalide

| Unde | Input | Ce apare | Rezultat |
|---|---|---|---|
| New exercise | nume gol | „Enter a name.” | ✅ |
| New exercise | nume care există deja | mesaj de duplicat (indexul `unique` din Room + verificare în ViewModel) | ✅ |
| Log set | greutate `-5`, `1.2.3`, `99999999999999999999` | „Enter a weight between 0 and 1000 kg.” | ✅ |
| Log set | reps gol sau `0` | „Enter reps between 1 and 100.” | ✅ |
| Edit set | reps `500` | „Enter reps between 1 and 100.” | ✅ |
| Coach – întrebare proprie | limită 300 de caractere (contor `0 / 300`) | ✅ |
| Login / Register | email invalid, parolă scurtă, parole diferite | erori sub câmp (`AuthValidation`, testat în `AuthValidationTest`) | ✅ |

## Ce s-a verificat și în cod

- Nicio conversie `toInt()` / `toDouble()` pe text scris de utilizator: peste tot `toIntOrNull()` / `toDoubleOrNull()`.
- Starea UI care trebuie să supraviețuiască rotirii e în ViewModel (`StateFlow`) sau în `rememberSaveable`; singurul `remember { mutableStateOf }` e ceasul care se actualizează în antrenamentul activ (se reface singur).
- Apelurile la server prind excepțiile și le transformă în erori tipizate (`ApiResult`), deci lipsa rețelei nu ajunge la UI ca excepție.
