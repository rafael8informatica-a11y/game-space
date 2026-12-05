# Game Booster

Game booster para Android inspirado no Game Space da RedMagic.

## Recursos
- **Game Space**: lista de jogos com botão para otimizar e abrir.
- **Modos**: Equilíbrio, Desempenho máximo e Bateria.
- **Monitor flutuante** arrastável: FPS, CPU, RAM, temperatura e bateria. Toque nele para abrir o painel de modos.
- **Menu em 3 abas** (Jogos, Turbo, Monitor) no estilo do Game Space, com grade de jogos e modo por jogo (segure o ícone).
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
