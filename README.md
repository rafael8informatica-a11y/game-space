<p align="center"><img src="docs/logo.png" width="160" alt="Game Booster"></p>

# Game Booster

Game booster para Android inspirado no Game Space da RedMagic.

## Recursos
- **Game Space**: lista de jogos com botão para otimizar e abrir.
- **Modos**: Equilíbrio, Desempenho máximo e Bateria.
- **Monitor flutuante** arrastável: FPS, CPU, RAM, temperatura e bateria. Toque nele para abrir o painel de modos.
- **Menu com trilho lateral** (Jogos, Turbo, Monitor, Restaurar), layout horizontal em paisagem e carrossel de jogos, com modo por jogo (segure o card).
- **Novos ajustes (Shizuku)**: encerramento profundo, bloquear dados em segundo plano, desligar localização, limitar brilho e reduzir resolução.
- **Resolução**: escala de 0 a 100% (mínimo seguro de 25%) com a resolução e o dpi finais exibidos antes de aplicar.
- **Mais ajustes**: limpar RAM periodicamente, proteção térmica automática, desativar desfoque de janelas e parar varreduras Wi-Fi/Bluetooth.
- **Novas abas**: Limpeza (RAM, cache, armazenamento), Rede (tipo de conexão, teste de ping) e painel de status do aparelho, com botão circular de otimização rápida.
- **Painel personalizável**: escolha quais atalhos aparecem no botão circular (RAM, cache, ping, captura, gravação, resolução, brilho e Não perturbe).
- **Menus laterais** no estilo Game Space: triângulo na borda esquerda (modos de desempenho, resolução, brilho) e na direita (ferramentas). Arraste o triângulo para cima ou para baixo.
- **Monitor**: uso real de CPU e GPU (quando o aparelho expõe) além de FPS.
- **Game Turbo**: Wi-Fi de baixa latência, alerta de temperatura, travar brilho automático, zerar animações, limpar cache e compilar o jogo (Shizuku).
- **Painel flutuante**: captura e gravação de tela (Shizuku).
- **Personalização**: métricas, tamanho do texto, opacidade, cor e posição.
- **Otimizações**: liberar RAM, Não perturbar, tela sempre ligada.
- **Shizuku (opcional)**: FPS real do jogo e perfis de sistema (perfil de jogo, economia de bateria, modo de desempenho fixo, taxa de atualização).

## Como compilar
- **Android Studio**: abra a pasta e execute o módulo `app`.
- **GitHub Actions**: o workflow `Build APK` gera o APK debug como artefato a cada push na `main`.

## Permissões
Overlay (obrigatória), Não perturbar (opcional) e Shizuku (opcional).

## Observações
Sem Shizuku, o FPS exibido é o da tela. Alguns comandos de sistema variam conforme a versão do Android e o fabricante; os não suportados são ignorados.

## Novidades
- Limpeza de RAM inteligente: só limpa quando a RAM livre está baixa, encerra apenas os apps mais pesados e respeita a lista de apps protegidos.
- Perfis prontos (Competitivo, Casual, Economia), taxa de atualização da tela, volume no jogo, dados móveis, Bluetooth e mostrar toques.
- Monitor: tempo de jogo, consumo da bateria, FPS mínimo, layout em uma linha e intervalo de atualização.
- Tempo jogado por jogo nos cards e novas opções por jogo (limpar cache, forçar parada, informações do app).
- Clock máximo (CPU, GPU e RAM): fixa as frequências no máximo no modo Desempenho máximo ou pelo atalho do menu. Exige Shizuku em modo root; sem root o Android nega.
- Monitor horizontal (uma linha compacta) como padrão; taxa de atualização conforme a tela do aparelho; visual dos cartões e do cabeçalho refinado.

## Atualizar sem desinstalar
- O projeto usa uma chave de assinatura fixa (`app/gamebooster.keystore`) e o `versionCode` sempre cresce, então cada build novo instala por cima do anterior.
- A cada push na `main`, o workflow publica uma **Release** com o APK. Dentro do app, em **Mais > Atualização**, informe `usuario/repositorio` e toque em **Verificar atualização**.
- A chave está no repositório de propósito (uso pessoal). Não use esse mesmo arquivo para publicar na Play Store.
- Só na primeira vez depois de adotar esta chave é preciso desinstalar a versão antiga (ela foi assinada com outra chave).
