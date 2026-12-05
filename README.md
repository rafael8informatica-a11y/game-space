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
