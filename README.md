# Cisco

O seu estagiário de bolso: um app de Android em forma de conversa. Você escreve o que precisa fazer, do jeito que falaria com uma pessoa, e ele anota e te avisa na hora certa.

## A ideia

Listas de tarefas e agendas pedem que você abra um formulário, escolha data, hora, repetição. Quem tem a cabeça cheia (e em especial quem tem TDAH) costuma desistir nessa etapa, e o que não foi anotado na hora se perde.

O Cisco tira esse atrito: você escreve uma frase e pronto.

> **você:** 1h passar na farmácia
> **Cisco:** Claro, Carol!
> *hoje às 17:00 (daqui a 1 hora) · passar na farmácia*

A linha pequena embaixo do balão é o "recibo": mostra o que ele entendeu, para você conferir sem ele precisar perguntar. Se entendeu errado, você escreve `erro`, ele desfaz, pergunta como você queria dizer e aprende a correção.

Três princípios guiam o resto:

- **Aviso que insiste.** Lembrar uma vez não basta para quem se distrai. Toda tarefa com hora que não recebe `feito` volta a avisar **de 2 em 2 minutos, sem limite**, até você dizer `feito` no chat (ou tocar em Feito na notificação). Cada aviso toca o som de despertador e vibra por muito tempo (3 vibrações de 1,5 s).
- **Tudo no celular.** As tarefas e a memória ficam no próprio aparelho. Não usa inteligência artificial, nem conta, nem nuvem: a conversa é entendida por regras escritas à mão (português do Brasil) e testadas.
- **Fala curto.** Respostas de uma linha, sem texto de assistente.

## O que ele faz

| Você escreve | O que acontece |
|---|---|
| `me lembra de pagar a luz amanhã às 9h` | marca o lembrete e mostra o recibo |
| `beber água daqui 5 minutos` | temporizador |
| `tomar remédio todo dia às 8h` | lembrete que se repete |
| `comprar pilhas` (sem hora) | só guarda na memória, sem cobrar |
| `hoje`, `amanhã`, `lista` | mostra as tarefas, numeradas |
| `feito 3`, `adia 10 min`, `muda pra amanhã às 14h`, `apaga 3` | conclui, adia, remarca e apaga |
| `guarde na memória ...` / `o que você sabe sobre ...?` | anotações sem lembrete, consultadas depois |
| `resetar dia`, `apagar memória` | recomeça o dia de hoje ou apaga a memória toda (com confirmação) |
| `diagnóstico` | confere se os avisos ainda estão agendados no Android |
| `ajuda` | mostra exemplos |

O texto completo dos comandos está em `core/Texts.kt`.

### Tarefas de todo dia (remédio, água...)

Nada vem programado. Na primeira vez (e de novo depois de `resetar cisco` ou `apagar memória`), o Cisco pergunta se você tem alguma tarefa que se repete todo dia e monta a rotina com as suas respostas:

1. o que é, escrito como um verbo (`tomar remédio de TDAH`, `beber água`);
2. quantas vezes por dia;
3. a hora do primeiro aviso;
4. de quantas em quantas horas são os outros avisos.

O primeiro aviso do dia é um alarme fixo, que toca todo dia mesmo se você nunca abrir o app. Na primeira abertura do dia, ou depois de 2 horas sem abrir, o Cisco pergunta se você já fez a dose do período. Quando você diz que fez ("tomei", "tomei às 14h"), ele marca o próximo aviso no intervalo que você definiu. A última dose do dia nunca passa das 21h. Dá para ter várias rotinas: `rotina diária` mostra, `adicionar rotina diária` acrescenta e `refazer rotina diária` recomeça.

### Página Tarefas

Além da conversa, o app tem uma página só de tarefas (menu de três pontinhos no topo da conversa, junto com o Histórico). Ela mostra as tarefas de todo dia, com os horários de cada dose, e os lembretes agrupados em Atrasados, Hoje, Amanhã, Depois e Sem hora. Em cada item dá para marcar como feito, editar (texto e quando, escrito como na conversa: "amanhã às 9h", "todo dia às 8h") e excluir. Excluir não pergunta nada: aparece "Desfazer" por 10 segundos.

### Aprendizado

O Cisco repara nos seus hábitos (a hora que você escolhe, quanto adia, quando conclui) por contagem simples, no próprio celular, e sugere horários com o tempo. `o que você aprendeu?` mostra o que ele reparou e `esquece o que aprendeu` apaga.

## Como funciona

```
app/src/main/kotlin/br/cbreder/cisco/
├── core/      lógica pura, sem Android: interpretador de frases, Brain, memória, cópia para o jarvis
├── android/   alarmes (AlarmManager), notificações, reinício do celular, configurações do sistema
└── ui/        a tela de conversa em Jetpack Compose
```

- **`core/`** roda na JVM e tem testes (mais de 200). O `Brain` recebe uma frase e devolve respostas, uma coisa de cada vez.
- **Avisos:** alarmes exatos do Android, que são reagendados quando o celular reinicia. Os botões Feito e Adiar da notificação equivalem a escrever o comando na conversa.
- **Memória:** um JSON no armazenamento interno do app, gravado com arquivo temporário e renomeação para não corromper.
- **Cópia opcional para o jarvis:** um servidor pessoal, pelo Tailscale. É só de ida, ele lê e nunca altera o que está no celular. `conectar jarvis <endereço>` liga e `desconectar jarvis` desliga. Sem o jarvis, nada muda.
- **Visual:** azul-marinho escuro com azul vivo nos balões, no avatar desenhado para ele. Segurar o dedo num balão apaga só aquela mensagem.

Este app é a reescrita em Kotlin nativo de uma versão web (TypeScript com Capacitor). A lógica e o formato da memória foram mantidos, para dar para importar a memória antiga.

## Rodar e testar

Requer o Android SDK e o JDK 21 (o Gradle 9 não roda no JDK mais novo).

```sh
export JAVA_HOME=/usr/lib/jvm/java-21-openjdk
./gradlew :app:testDebugUnitTest      # testes
./gradlew :app:assembleDebug          # APK em app/build/outputs/apk/debug/
./gradlew :app:installDebug           # instala no aparelho conectado por adb
```

Para trazer a memória do app antigo (ou a `memoria.json` do jarvis), coloque o JSON em `files/importar.json` do app **antes** de abri-lo pela primeira vez. Se já existe memória, o arquivo é ignorado. Detalhes em [`app/README.md`](app/README.md).

No primeiro uso, aceite as notificações e permita "Alarmes e lembretes". Em celulares Xiaomi, deixe o Cisco sem restrição de bateria e com início automático; sem isso o sistema pode matar os alarmes.

## Estado

Uso pessoal, em teste no dia a dia. Testado no emulador e em um aparelho; a insistência de 2 em 2 minutos e o pareamento com o jarvis ainda estão sendo validados no uso real.

## Licença

MIT. Veja [`LICENSE`](LICENSE).
