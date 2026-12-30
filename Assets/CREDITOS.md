# Créditos de assets

CC BY exige manter o crédito, que também aparece no app, nos ajustes do Cinema.

| Asset | Autor | Licença | Origem |
| --- | --- | --- | --- |
| Sala do Cinema (`Labstream/Platforms/visionOS/Cinema/Resources/cinema_room*`), derivada de `cinema/movie theater_[interior]`: escalada, simplificada, com novas texturas e luz assada | Comicaroid (yuuuusukeeee) | [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/) | [Sketchfab](https://sketchfab.com/3d-models/cinemamovie-theater-interior-dcaf6cdebcad4f03879c24186da257ee), arquivo via [Objaverse](https://huggingface.co/datasets/allenai/objaverse) |
| Veludo das poltronas, assado na sala: `velour_velvet` | colormass, Rico Cilliers | CC0 | [Poly Haven](https://polyhaven.com/a/velour_velvet) |
| Tecido das paredes, assado na sala: `cotton_jersey` | colormass, Rico Cilliers | CC0 | [Poly Haven](https://polyhaven.com/a/cotton_jersey) |
| Carpete, assado na sala: `dirty_carpet` | Rohit Seervi | CC0 | [Poly Haven](https://polyhaven.com/a/dirty_carpet) |

A versão Android XR (`android/app/src/main/assets/xr/cinema_room.glb`) é a mesma sala, convertida por `android/tools/build_cinema_glb.py`.

Para recriar a sala, baixe esses arquivos e rode `scripts/cinefin-build-room.py`.
