package br.cbreder.cisco.core

// Textos fixos do Cisco: ajuda e apresentação. Gerado a partir de src/texts.ts.

val HELP: String = listOf(
    "É só falar comigo como falaria com uma pessoa. Por exemplo:",
    "- 1h passar na farmácia",
    "- me lembra de ligar pro dentista amanhã às 10h",
    "- me chama daqui 40 minutos",
    "- tomar remédio todo dia às 8h",
    "- comprar pilhas (sem hora: só guardo na memória, sem responder; aparece quando você perguntar ou na \"lista\")",
    "",
    "E depois:",
    "- \"o que tenho hoje?\", \"amanhã\", \"lista\"",
    "- \"feito\", \"feito farmácia\" ou \"feito 3\"",
    "- \"adia 10 min\", \"muda pra amanhã às 14h\"",
    "- \"apaga comprar pilhas\" ou \"apaga 3\"",
    "",
    "Se você não responder um aviso, eu insisto de minuto em minuto até você dizer \"feito\".",
    "",
    "Tarefas de todo dia (remédio, água...): na primeira vez eu pergunto quais são, quantas vezes por dia, a hora do primeiro aviso e o intervalo. O primeiro aviso do dia toca sempre; os outros eu marco quando você diz que fez (\"tomei\", \"tomei às 14h\", \"não tomei\", \"me lembre em 10 minutos\"). \"rotina diária\" mostra, \"refazer rotina diária\" recomeça e \"adicionar rotina diária\" acrescenta mais uma.",
    "",
    "Pra eu só guardar uma informação (sem lembrete):",
    "- guarde na memória: a senha do wi-fi da vó fica atrás do roteador",
    "- e depois: \"o que você sabe sobre wi-fi?\", \"você lembra do wi-fi?\", \"memória\"",
    "",
    "Outras coisas:",
    "- \"me chama de ...\" muda o nome que eu uso com você",
    "- \"erro\" se eu entender errado: desfaço o que fiz e pergunto como você queria dizer; aí eu aprendo (\"o que você aprendeu?\" mostra, \"esquece as correções\" apaga)",
    "- \"apagar última mensagem\" desfaz a última conversa (e o que ela criou); segurar o dedo num balão apaga só ele",
    "- \"resetar dia\" esquece as doses de hoje e pergunta do remédio de novo; \"apagar memória\" limpa tudo (pede confirmação)",
    "- \"limpar conversa\" apaga as mensagens da tela (tarefas e o que guardei continuam)",
    "- \"o que você aprendeu?\" / \"esquece o que aprendeu\": os seus hábitos que eu reparei",
    "- \"diagnóstico\" se algum aviso não chegar",
    "- \"conectar jarvis <endereço>\" manda uma cópia da memória pro jarvis (pelo Tailscale); \"jarvis\" mostra a última cópia; \"desconectar jarvis\" para",
).joinToString("\n")

// Primeira conversa: para que serve e como usar (uma mensagem por assunto)
val ONBOARDING: List<String> = listOf(
    "Oi! Eu sou o Cisco, seu estagiário. Meu trabalho é anotar o que você precisa fazer e te lembrar na hora certa.",
    listOf(
        "Pra me pedir alguma coisa, é só escrever como você falaria com uma pessoa. Por exemplo:",
        "- 1h passar na farmácia",
        "- me lembra de pagar a luz amanhã às 9h",
        "- tomar remédio todo dia às 8 da noite",
        "- comprar pilhas (sem hora: eu só guardo, sem responder)",
    ).joinToString("\n"),
    listOf(
        "Como eu te aviso:",
        "- Com hora: na hora certa o celular vibra e aparece um aviso, mesmo com o app fechado. Se você não responder, eu insisto de minuto em minuto até você dizer \"feito\".",
        "- Sem hora: eu só guardo na memória, sem responder (embaixo da sua mensagem aparece \"guardado na memória\"). Aparece quando você perguntar: \"lista\", \"memória\" ou \"o que você sabe sobre ...?\".",
    ).joinToString("\n"),
    listOf(
        "Depois é só conversar comigo:",
        "- \"o que tenho hoje?\" ou \"lista\"",
        "- \"feito\" quando terminar",
        "- \"adia 10 min\" ou \"muda pra amanhã às 14h\"",
        "- \"guarde na memória ...\" pra eu só guardar uma informação, e \"o que você sabe sobre ...?\" pra eu lembrar",
        "Com o tempo eu vou reparando nos seus horários e te dou sugestões.",
    ).joinToString("\n"),
    "Tudo fica neste celular, sem inteligência artificial. A internet só é usada se você conectar o jarvis (aí ele recebe uma cópia da memória, pelo Tailscale). Se quiser rever esta explicação, escreva \"como usar\"; pra lista de comandos, \"ajuda\".",
)

const val ASK_NAME = "Antes de começar: como você quer que eu te chame?"
const val ASK_NAME_LATER = "Ah, ainda não sei o seu nome. Como você quer que eu te chame?"
