# Cinelume

Client Jellyfin para iPhone, iPad, Mac e Apple Vision Pro, com sala de cinema imersiva no Vision
Pro. "Cinefin" é o nome interno do projeto e do repositório. É um derivado do
[Labstream](https://github.com/jlipworth/Labstream) (GPL-3.0 com exceção para App Store).

- Créditos de assets: [Assets/CREDITOS.md](Assets/CREDITOS.md)

O `README.md` original do Labstream fica intacto para simplificar a sincronização com o upstream.
O Cinelume não é afiliado ao Labstream nem ao projeto Jellyfin.

## Remotes

| Remote | Destino | Uso |
| --- | --- | --- |
| `origin` | `eliel9012/cinefin` (privado) | Trabalho do projeto |
| `upstream` | `jlipworth/Labstream` | Somente leitura, para `git fetch upstream` |

## Licença

O código continua sob GPL-3.0 (`LICENSE` e `APP-STORE-EXCEPTION.md`). O código-fonte de cada versão
distribuída fica em [cinefin-source](https://github.com/eliel9012/cinefin-source), sob a mesma
licença.

## Testes contra servidor real (2026-11-01)

Simulador visionOS, Jellyfin 12.2, probes DEBUG em `Labstream/Shared/Debug/DebugCinefin*.swift`.

| Área | Resultado |
| --- | --- |
| H.264/E-AC-3 em MKV, HEVC em MKV e MP4 | Remux sem recodificar, imagem conferida |
| MPEG-4 em AVI, AV1 em WebM | Pedem consentimento, depois tocam recodificados |
| Limite de 720, 1500 e 4000 kbps no meio da reprodução | 985, 1696 e 4211 kbps baixados, sem travar |
| Sala de Cinema | Entrada e saída pelo fluxo real, vídeo na tela, sem travar |
| Download de episódio | Arquivo `.mp4` completo, "Play Offline" toca do disco na sala |
| Música | M4A e FLAC: tocar, buscar, próxima; download offline |

`hev1` em MP4 fica sem imagem no AVFoundation, então o perfil de streaming do Jellyfin só aceita
`hvc1` (e `dvh1` com Dolby Vision) em direct play; o restante passa pela via HLS.

Só no headset dá para validar som audível, conforto, HDR, olhar e pinça. Troca de faixa de áudio
não foi provada: o item testado só tinha uma faixa.
