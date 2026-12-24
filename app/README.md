# Cisco (Kotlin)

Port nativo do Cisco (antes um app web em Capacitor). Mesma lógica, mesmo formato de memória.

- `core/`: tudo que não depende do Android (parser, regras, Brain, memória, jarvis). Testado na JVM.
- `android/`: alarmes (`AlarmManager`), notificações, configurações do sistema, reinício do celular.
- `ui/`: a tela de conversa em Jetpack Compose (tons de azul, avatar do Cisco).

## Comandos

```sh
export JAVA_HOME=/usr/lib/jvm/java-21-openjdk   # o Gradle 9 não roda no JDK 27
./gradlew :app:testDebugUnitTest                # testes (core)
./gradlew :app:assembleDebug                    # APK em app/build/outputs/apk/debug/
```

## Trazer a memória do app antigo

Copie o JSON do app antigo (ou a `memoria.json` do jarvis, que também serve) para `files/importar.json`
do app novo (debug: `adb push` + `run-as br.cbreder.cisco cp ... files/importar.json`) **antes** de abrir
o app pela primeira vez. Se já existe memória no app novo, o arquivo é ignorado.
