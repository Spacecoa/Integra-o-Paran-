# RotaGrid — Integração Logística, Roteamento Inteligente e Mapas Offline

**RotaGrid** é um aplicativo Android nativo (Kotlin + Jetpack Compose + Material 3) voltado para operação e intermediação logística com rastreamento em tempo real, algoritmos modernos de despacho e otimização multi-parada, visualização em APIs gratuitas de mapas e funcionamento garantido offline.

---

## Sumário

1. [Capacidades do Aplicativo](#1-capacidades-do-aplicativo)
2. [Arquitetura e Tecnologias](#2-arquitetura-e-tecnologias)
3. [Cálculos e Algoritmos (Documentação Aberta)](#3-cálculos-e-algoritmos-documentação-aberta)
   - [3.1 Geometria Geoespacial e Detecção de Desvio (`GeoUtils`)](#31-geometria-geoespacial-e-detecção-de-desvio-geoutils)
   - [3.2 Roteamento em Grafo Viário Offline com A* (`OfflineRoadRouter`)](#32-roteamento-em-grafo-viário-offline-com-a-offlineroadrouter)
   - [3.3 Otimização Multi-Parada com Precedência e Busca Local 2-Opt (`RouteOptimizer`)](#33-otimização-multi-parada-com-precedência-e-busca-local-2-opt-routeoptimizer)
   - [3.4 Algoritmo de Intermediação Multifator estilo Uber/99 (`DispatchMatchingEngine`)](#34-algoritmo-de-intermediação-multifator-estilo-uber99-dispatchmatchingengine)
   - [3.5 Roteamento Real Online com Fallback Offline (`OsrmRoutingApi`)](#35-roteamento-real-online-com-fallback-offline-osrmroutingapi)
   - [3.6 Progresso da Jornada por ETA e Custo Estimado da Entrega](#36-progresso-da-jornada-por-eta-e-custo-estimado-da-entrega)
4. [Integração de Mapas Online e Offline](#4-integração-de-mapas-online-e-offline)
5. [Simulações em Tempo Real para Verificação Prévia](#5-simulações-em-tempo-real-para-verificação-prévia)
6. [Estrutura do Código e Testes](#6-estrutura-do-código-e-testes)

---

## 1. Capacidades do Aplicativo

### Mapa ao Vivo e Sobreposição Uber/99 (`MapTrackingScreen` & `OsmdroidRouteMap`)
- **Visualização em tela cheia** usando `OSMDroid` com tiles gratuitos de ruas e controles circulares de zoom e centralização.
- **Marcadores customizados no mapa (`OsmdroidRouteMap`)**:
  - **Ponto de Partida (`PARTIDA`)**: pino verde esmeralda com anel concêntrico de origem que permanece ancorado no local inicial da entrega mesmo após a coleta (conectado ao veículo por linha tracejada de trecho concluído).
  - **Localização Atual do Veículo**: marcador direcional com aura GPS (azul em rota / vermelho em desvio), cone frontal de direção rotacionado pelo azimute em tempo real e silhueta superior específica do veículo (`Moto Express`, `Bike Cargo`, `Fiorino Utilitário` ou `Van Refrigerada`).
  - **Destino Final (`DESTINO`)**: pino escuro estilo Uber/99 com bandeira quadriculada de chegada, mantendo pinos numerados exclusivos para paradas intermediárias sem sobreposição.
- **Sobreposição inferior flutuante** (`delivery_bottom_overlay`) contendo:
  - **Indicador animado com pulsação contínua** (`AnimatedStatusBeacon`: halo expansivo com fade + núcleo pulsante) sinalizando rastreamento ativo em tempo real.
  - **Transições suaves** (`AnimatedContent` e `animateColorAsState`) para mudança de status (*A caminho da coleta*, *Em trânsito para entrega*, *Recalculando trajeto*, *Entregas concluídas*).
  - **ETA em destaque** com tempo restante em minutos e horário previsto de chegada (`Chegada HH:mm`).
  - **Barra de progresso visual dinâmica baseada no ETA** (`DeliveryJourneyProgressBar`): exibe percentual concluído do trajeto e ETA total restante em tempo real até atingir `100%` na entrega final.
  - **Custo estimado da entrega baseado na distância da rota**: linha dinâmica mostrando a distância da rota atual (`km`) e o custo estimado (`R$`), recalculado automaticamente sempre que o trajeto muda.
  - **Cartão do motorista** com iniciais, nome completo, nota (`★`), código do veículo, distância até a próxima parada e ação rápida (`Coletar` / `Entregar`).
  - **Menu discreto de opções (`⋮`)** dentro da sobreposição com troca de motorista, painel de testes e opção **"Cancelar entrega"** protegida por diálogo de confirmação (`AlertDialog`), evitando cliques acidentais e devolvendo o pedido à fila de intermediação.

### Intermediação de Pedidos (`DispatchBrokerageScreen`)
- Fila de pedidos pendentes no formato de cartões de oferta limpos (valor em R$, urgência, pontuação de match `%` e conector vertical **Coleta `●` → Entrega `■`**).
- **Auto-Despacho Ótimo em 1 toque**: distribui todos os pedidos pendentes respeitando capacidade restante (`kg`) de cada veículo e maximizando o score global.
- **Divulgação progressiva**: expansor *"Ver score do algoritmo e opções"* exibindo o detalhamento completo dos critérios (`Proximidade`, `Lote`, `Carga`, `Offline`) e candidatos alternativos.
- **Criação de novos pedidos** via bottom sheet com escolha de hubs de coleta/entrega, peso e nível de SLA (`Padrão`, `Expresso`, `Crítico SLA`).

### Otimizador de Rotas (`RouteOptimizerScreen`)
- Seletor de critério de roteamento: **Mais Rápida**, **Mais Curta** ou **Econômica**.
- Alternador da busca local **2-Opt + Prioridade SLA** para comparar em tempo real a rota otimizada contra a ordem simples de chegada (FIFO).
- Cartão de eficiência exibindo distância total, tempo estimado, quilômetros economizados, percentual de ganho e `kg` de CO₂ evitados.
- Linha do tempo vertical das paradas com ETA acumulado, resumo das vias e selo de cobertura offline.

### Mapas Offline e Cache Regional (`OfflineMapsScreen`)
- Gerenciador de pacotes regionais metropolitanos (*Centro & Paulista*, *Zona Sul & Berrini*, *Zona Oeste & Marginal*, *Corredor Anchieta & ABC*, *Zona Leste & Guarulhos*).
- Download real de tiles raster em disco com barra de progresso, contagem de tiles e tamanho em `MB` persistidos no **Room**.
- Interruptor **Forçar Modo Offline** (corta chamadas externas e comprova operação 100% local) e **Modo Noturno**.

---

## 2. Arquitetura e Tecnologias

- **Linguagem & UI**: Kotlin, Jetpack Compose, Material Design 3, Edge-to-Edge com `NavigationBar` (compacto) e `NavigationRail` (telas médias/expandidas).
- **Arquitetura**: MVVM (`LogisticsViewModel` + `StateFlow`) com camada de domínio pura (`domain/model`, `domain/algorithms`) separada da camada de dados (`data/local`, `data/remote`, `data/offline`, `data/location`, `data/preferences`).
- **Persistência Local**: Room Database (`DeliveryOrderEntity`, `CourierEntity`, `OfflineRegionEntity`) + Jetpack DataStore (`AppPreferences`).
- **Localização Real**: Google Play Services `FusedLocationProviderClient` (`LiveLocationTracker`) com fluxo de permissão em tempo de execução (`ACCESS_FINE_LOCATION` / `ACCESS_COARSE_LOCATION`).
- **Rede e Mapas**: `OkHttp` + `OSMDroid` + `OSRM Public API`.

---

## 3. Cálculos e Algoritmos (Documentação Aberta)

Todos os cálculos abaixo estão implementados de forma determinística e auditável no pacote `com.example.domain.algorithms`.

### 3.1 Geometria Geoespacial e Detecção de Desvio (`GeoUtils`)

1. **Distância de Haversine** (em quilômetros, raio médio da Terra $R = 6371{,}0\text{ km}$):
   $$a = \sin^2\left(\frac{\Delta\phi}{2}\right) + \cos(\phi_1)\cos(\phi_2)\sin^2\left(\frac{\Delta\lambda}{2}\right)$$
   $$d_{\text{km}} = 2 R \cdot \operatorname{atan2}(\sqrt{a}, \sqrt{1-a})$$

2. **Azimute / Direção (*Bearing*)** em graus ($[0^\circ, 360^\circ)$) para orientar o ícone do veículo:
   $$\theta = \left(\operatorname{deg}\left(\operatorname{atan2}\left(\sin\Delta\lambda\cos\phi_2,\; \cos\phi_1\sin\phi_2 - \sin\phi_1\cos\phi_2\cos\Delta\lambda\right)\right) + 360\right) \bmod 360$$

3. **Detecção de Desvio de Rota (*Off-Route*)**:
   - Para cada segmento $[A_i, A_{i+1}]$ da polilinha ativa, projeta-se a posição atual $P$ sobre o segmento usando o parâmetro limitado $t \in [0, 1]$:
     $$t = \operatorname{clamp}\left(\frac{(P - A_i) \cdot (A_{i+1} - A_i)}{\|A_{i+1} - A_i\|^2},\; 0,\; 1\right)$$
   - A distância mínima até a rota é $d_{\text{desvio}} = \min_i d_{\text{Haversine}}(P, A_i + t(A_{i+1} - A_i)) \times 1000\text{ m}$.
   - Quando $d_{\text{desvio}} > 180\text{ m}$ durante GPS ativo ou teste de desvio, o sistema dispara o estado `isOffRoute = true` e habilita o recálculo imediato.

4. **Interpolação por Comprimento de Arco**:
   - Converte a fração de progresso $f \in [0, 1]$ em uma posição exata ao longo do somatório dos comprimentos dos segmentos da polilinha, retornando coordenada e azimute local.

---

### 3.2 Roteamento em Grafo Viário Offline com A* (`OfflineRoadRouter`)

Quando o dispositivo está offline (ou como base inicial instantânea), as rotas entre dois pontos arbitrários $(P_{\text{origem}}, P_{\text{destino}})$ são resolvidas sobre um **grafo viário metropolitano local** com **20 nós logísticos** (hubs e cruzamentos arteriais) e **35 arestas bidirecionais**, cada qual com velocidade média $v_e$ ($\text{km/h}$) e fator de consumo/inclinação $p_e$.

- **Acesso curto ($d < 0{,}75\text{ km}$ ou mesmo nó mais próximo)**:
  - Distância viária estimada: $d_{\text{via}} = \max(0{,}25,\; d_{\text{Haversine}} \times 1{,}18)$.
  - Tempo estimado: $\Delta t = \max\left(2,\; \operatorname{round}\left(\frac{d_{\text{via}}}{34{,}0 \cdot m_{\text{veículo}}} \times 60\right)\right)$.

- **Busca A\* no Grafo ($f(n) = g(n) + h(n)$)**:
  - Cada aresta aplica um fator de tortuosidade urbana de $1{,}12$ sobre a distância Haversine entre os nós: $d_{\text{seg}} = d_{\text{Haversine}}(u, v) \times 1{,}12$.
  - **Custo da aresta $c(u, v)$** e **Heurística admissível $h(n)$** por objetivo e multiplicador do veículo $m_{\text{veículo}}$:

| Objetivo | Custo da Aresta $c(u, v)$ | Heurística $h(n \to \text{destino})$ |
| :--- | :--- | :--- |
| **Mais Rápida** | $\dfrac{d_{\text{seg}}}{\max(12,\; v_e \cdot m_{\text{veículo}})} \times 60$ (min) | $\dfrac{d_{\text{Haversine}}(n, \text{dest})}{72{,}0 \cdot m_{\text{veículo}}} \times 60$ |
| **Mais Curta** | $d_{\text{seg}}$ (km) | $d_{\text{Haversine}}(n, \text{dest})$ |
| **Econômica** | $d_{\text{seg}} \cdot p_e$ | $d_{\text{Haversine}}(n, \text{dest}) \times 0{,}86$ |

- **Multiplicadores por Tipo de Veículo**:
  - `Moto Express`: $m = 1{,}25$ | Carga máx: $30\text{ kg}$ | Consumo: $0{,}032\text{ L/km}$ | $\text{CO}_2$: $72\text{ g/km}$
  - `Fiorino Utilitário`: $m = 0{,}96$ | Carga máx: $650\text{ kg}$ | Consumo: $0{,}095\text{ L/km}$ | $\text{CO}_2$: $215\text{ g/km}$
  - `Van Refrigerada`: $m = 0{,}88$ | Carga máx: $1200\text{ kg}$ | Consumo: $0{,}128\text{ L/km}$ | $\text{CO}_2$: $290\text{ g/km}$
  - `Bike Cargo`: $m = 0{,}78$ | Carga máx: $45\text{ kg}$ | Consumo: $0\text{ L/km}$ | $\text{CO}_2$: $0\text{ g/km}$

---

### 3.3 Otimização Multi-Parada com Precedência e Busca Local 2-Opt (`RouteOptimizer`)

Cada pedido gera até duas paradas: `COLETA` e `ENTREGA`. O otimizador resolve o Problema de Roteamento com Coleta e Entrega (PDVRP) garantindo **restrição estrita de precedência** (nenhuma `ENTREGA` pode ocorrer antes de sua respectiva `COLETA`).

#### Passo 1 — Construção Gulosa com Peso de Urgência (*Priority-Aware Nearest Neighbor*)
Partindo da posição atual do entregador, em cada passo escolhe-se apenas entre paradas viáveis (todas as `COLETA`s pendentes + `ENTREGA`s cuja coleta já foi visitada) minimizando:
$$\text{custo}_{\text{escolha}} = d_{\text{Haversine}}(\text{atual}, \text{candidato}) \times f_{\text{objetivo}}$$
onde o fator de prioridade de urgência $u$ é:
- `CRITICO` (SLA 25 min): $u = 0{,}58$ (reduz custo aparente em 42% para priorizar atendimento)
- `EXPRESSO` (SLA 45 min): $u = 0{,}78$
- `NORMAL` (SLA 90 min): $u = 1{,}00$

E o fator de objetivo é:
- `MAIS_RAPIDA`: $f = u$
- `MAIS_CURTA`: $f = 0{,}92 + 0{,}08 \cdot u$
- `ECONOMICA`: $f = 0{,}95$

#### Passo 2 — Refinamento por Busca Local 2-Opt com Validação de Precedência
Sobre a sequência inicial, executam-se até **40 iterações** testando a inversão de todo sub-trecho $[i..j]$ ($0 \le i < j < N$):
1. Verifica-se `isPrecedenceValid(sequência)` (se cada `ENTREGA` continua após sua `COLETA`).
2. Calcula-se o custo total da sequência considerando tempo acumulado e **penalidade de violação de SLA**:
   $$t_{\text{passo}} = \frac{d_{\text{Haversine}} \times 1{,}15}{38{,}0 \cdot m_{\text{veículo}}} \times 60$$
   $$\text{penalidade}_{\text{SLA}} = \begin{cases} (t_{\text{acumulado}} - \text{SLA}_{\text{min}}) \times 0{,}45 \times w_{\text{urgência}}, & \text{se ENTREGA e } t_{\text{acumulado}} > \text{SLA}_{\text{min}} \\ 0, & \text{caso contrário} \end{cases}$$
   com $w_{\text{urgência}} \in \{1{,}0\text{ (Padrão)},\; 1{,}45\text{ (Expresso)},\; 2{,}0\text{ (Crítico)}\}$.
3. A função objetivo avaliada em cada troca 2-Opt é:
   - `MAIS_RAPIDA`: $\sum (t_{\text{passo}} + \text{penalidade}_{\text{SLA}})$
   - `MAIS_CURTA`: $\sum (d_{\text{via}} + 0{,}25 \cdot \text{penalidade}_{\text{SLA}})$
   - `ECONOMICA`: $\sum (1{,}05 \cdot d_{\text{via}} + 0{,}20 \cdot \text{penalidade}_{\text{SLA}})$
4. Se a inversão reduzir o custo em mais de $10^{-4}$, a nova sequência é adotada.

#### Passo 3 — Comparação Justa vs Baseline FIFO e Ganhos Ambientais
- A sequência otimizada é comparada com a ordem FIFO simples (coleta e entrega na ordem original dos pedidos), obtendo:
  - $\Delta\text{km} = \max(0,\; d_{\text{baseline}} - d_{\text{otimizada}})$
  - $\text{Eficiência (\%)} = \operatorname{clamp}\left(\operatorname{round}\left(\frac{\Delta\text{km}}{d_{\text{baseline}}} \times 100\right),\; 0,\; 65\right)$
  - $\text{Combustível economizado (L)} = \Delta\text{km} \times \text{consumo}_{\text{veículo}}$
  - $\text{CO}_2\text{ evitado (kg)} = \frac{\Delta\text{km} \times \text{emissão}_{\text{g/km}}}{1000}$

---

### 3.4 Algoritmo de Intermediação Multifator estilo Uber/99 (`DispatchMatchingEngine`)

Para cada par $(\text{Pedido}, \text{Entregador})$, o motor calcula uma pontuação transparente de **0 a 100 pontos** composta por 5 dimensões:

| Dimensão | Peso Máx. | Cálculo Exato |
| :--- | :---: | :--- |
| **1. Proximidade & Deslocamento Vazio** | **35 pts** | $\text{deadhead} = d_{\text{Haversine}}(\text{entregador}, \text{coleta}) \times 1{,}15$<br>$\text{score} = \operatorname{clamp}(\operatorname{round}(35 - 2{,}4 \cdot \text{deadhead}),\; 4,\; 35)$ |
| **2. Sinergia de Agrupamento (*Pooling*)** | **25 pts** | Se entregador livre: **21 pts**.<br>Se já possui entregas ativas: calcula a distância média $\bar{d}$ entre a coleta/entrega do novo pedido e os destinos das entregas atuais:<br>$\text{score} = \operatorname{clamp}(\operatorname{round}(25 - 2{,}8 \cdot \bar{d}),\; 4,\; 25)$ |
| **3. Adequação de Capacidade** | **15 pts** | **0 pts** se peso exceder carga livre.<br>**15 pts** se carga leve ($\le 15\text{ kg}$) em Moto/Bike Cargo ou carga pesada ($> 25\text{ kg}$) em Fiorino/Van.<br>**11 pts** nos demais casos compatíveis. |
| **4. Urgência & Fit de SLA** | **15 pts** | $\text{ETA}_{\text{coleta}} = \max\left(2,\; \operatorname{round}\left(\frac{\text{deadhead}}{36{,}0 \cdot m_{\text{veículo}}} \times 60\right)\right)$<br>`CRITICO`: **15 pts** se Moto Express e $\text{ETA} \le 12\text{ min}$, senão **10**.<br>`EXPRESSO`: **14 pts** se $\text{ETA} \le 18\text{ min}$, senão **9**.<br>`NORMAL`: **12 pts**. |
| **5. Prontidão de Mapa Offline** | **10 pts** | **10 pts** se a região de destino já está em cache offline no entregador ou dispositivo; caso contrário, **3 pts**. |

**Auto-Despacho Ótimo (`computeAutoDispatchPlan`)**:
1. Ordena os pedidos pendentes por $\text{peso}_{\text{urgência}}$ decrescente e depois por valor (`payoutBrl`) decrescente.
2. Para cada pedido, filtra entregadores disponíveis cuja carga acumulada projetada respeita `maxWeightKg`, recalcula `scorePair` considerando os pedidos já alocados na mesma rodada (capturando sinergia de lote em tempo real) e atribui ao candidato de maior pontuação.

---

### 3.5 Roteamento Real Online com Fallback Offline (`OsrmRoutingApi`)

- Quando o app está conectado (`offlineModeEnabled == false`), após o `RouteOptimizer` definir a sequência ótima de paradas, `enrichWithStreetApi(...)` consulta a API pública gratuita **OSRM** (`router.project-osrm.org/route/v1/driving/...?overview=full&geometries=geojson&steps=true`) com cache em memória (`ConcurrentHashMap`).
- A polilinha retorna coordenadas reais seguindo ruas, avenidas e conversões, além dos nomes das vias principais.
- Caso o dispositivo entre em modo offline ou ocorra indisponibilidade de rede, o sistema mantém instantaneamente a rota calculada pelo `OfflineRoadRouter` (grafo A\* local) sem qualquer interrupção para o motorista.

---

### 3.6 Progresso da Jornada por ETA e Custo Estimado da Entrega

1. **Progresso Dinâmico da Entrega Baseado no ETA (`LogisticsViewModel` + `DeliveryJourneyProgressBar`)**:
   - Para cada combinação ativa `(entregador, pedidos ativos)`, registra-se o ETA base inicial da jornada $\text{ETA}_{\text{inicial}}$ (em minutos).
   - A cada atualização de posição (GPS real, simulação `1x`/`2x`/`5x` ou conclusão de parada), calcula-se o ETA restante contínuo somando o tempo exato até a próxima parada com os trechos subsequentes da rota:
     $$\text{ETA}_{\text{restante}} = \frac{d_{\text{próxima parada}} \cdot 1{,}15}{36{,}0 \cdot m_{\text{veículo}}} \times 60 + \sum_{k > 1} \Delta t_{\text{segmento } k}$$
   - A fração exibida na barra de progresso da sobreposição é:
     $$\text{progresso}_{\text{ETA}} = \begin{cases} 1{,}0, & \text{se todas as paradas concluídas} \\ \operatorname{clamp}\left(\dfrac{\text{ETA}_{\text{inicial}} - \text{ETA}_{\text{restante}}}{\text{ETA}_{\text{inicial}}},\; 0,\; 0{,}99\right), & \text{se há entregas em andamento} \end{cases}$$

2. **Custo Estimado Dinâmico por Distância da Rota (`RouteOptimizer.estimateDeliveryCostBrl`)**:
   - Sempre que a distância total da rota ativa $D_{\text{rota}}$ (em $\text{km}$, obtida via OSRM online ou grafo A\* offline) é recalculada — seja por troca de critério (*Mais Rápida* / *Mais Curta* / *Econômica*), ativação de *2-Opt*, aceite/inserção/cancelamento de pedidos, conclusão de parada, troca de veículo ou recálculo pós-desvio — o custo estimado é atualizado por:
     $$\text{Custo (R\$)} = \text{TaxaBase}_{\text{veículo}} + \left(D_{\text{rota}} \times \text{TarifaKm}_{\text{veículo}}\right)$$

   | Veículo | Taxa Base ($\text{R\$}$) | Tarifa por km ($\text{R\$/km}$) |
   | :--- | :---: | :---: |
   | **Bike Cargo** | $\text{R\$ } 10{,}00$ | $\text{R\$ } 2{,}80$ |
   | **Moto Express** | $\text{R\$ } 12{,}00$ | $\text{R\$ } 3{,}60$ |
   | **Fiorino Utilitário** | $\text{R\$ } 24{,}00$ | $\text{R\$ } 4{,}90$ |
   | **Van Refrigerada** | $\text{R\$ } 32{,}00$ | $\text{R\$ } 5{,}80$ |

---

## 4. Integração de Mapas Online e Offline

Implementada em `OfflineMapTileEngine.kt` e `OsmdroidRouteMap.kt`:
- **Provedores gratuitos sem API Key**:
  - **Modo Claro**: Esri ArcGIS *World Street Map* (`server.arcgisonline.com/.../World_Street_Map`) com fallback automático para **OpenStreetMap** (`tile.openstreetmap.org`).
  - **Modo Escuro**: Esri ArcGIS *World Dark Gray Base* com fallback para OpenStreetMap.
- **Armazenamento Offline por Região**:
  - Converte caixas delimitadoras `(minLat..maxLat, minLon..maxLon)` em coordenadas Slippy Map `(z, x, y)` nos níveis de zoom `12..14`:
    $$x = \left\lfloor \frac{\text{lon} + 180}{360} \cdot 2^z \right\rfloor, \qquad y = \left\lfloor \frac{1 - \frac{\ln(\tan\phi + \sec\phi)}{\pi}}{2} \cdot 2^z \right\rfloor$$
  - Persiste os PNGs localmente (`tiles_osm_light_v2/` e `tiles_osm_dark_v2/`) e registra contagem de tiles e megabytes no banco Room.
- **Sintetizador Cartográfico Vetorial Offline**:
  - Caso um tile não esteja baixado e o aparelho esteja sem internet (ou em *Modo Offline Forçado*), `renderOfflineVectorTileBitmap` projeta dinamicamente sobre o canvas `256x256` a malha urbana, corredores arteriais do grafo A\* e rótulos de hubs para aquela coordenada `(z, x, y)`, evitando áreas cinzas vazias.

---

## 5. Simulações em Tempo Real para Verificação Prévia

O aplicativo inclui ferramentas embutidas na tela do mapa para validar todos os fluxos antes de ir a campo:

1. **Simulação Contínua de Rota (`1x`, `2x`, `5x`)**:
   - Move o marcador do motorista ativo ao longo da polilinha real a cada `360 ms` com velocidade simulada variável, rotação de azimute, barra de progresso, contagem regressiva de ETA e check-in automático ao se aproximar a `< 140 m` de cada parada.
   - Anima simultaneamente os demais veículos da frota no mapa.
2. **Simulação de Oferta ao Vivo (`Oferta 99/Uber`)**:
   - Exibe um cartão flutuante no topo com contagem regressiva de **15 segundos**, valor da corrida, `%` de match e botões **Aceitar Corrida** (insere e recalcula a rota imediatamente) ou **Recusar**.
3. **Simulação de Desvio de Rota (`Testar Desvio`)**:
   - Desloca o veículo para fora do corredor calculado, aciona o detector geométrico (`> 180 m`), exibe o banner de alerta e permite testar o recálculo em 1 toque.
4. **Inserção Urgente (`+ Urgente`) e Queda de Sinal (`API` ↔ `Offline`)**:
   - Permite injetar um pedido `CRITICO` no meio do turno e alternar entre API online e modo offline a qualquer instante.

---

## 6. Estrutura do Código e Testes

```text
app/src/main/java/com/example/
├── MainActivity.kt                        # Navegação adaptativa (NavigationBar / NavigationRail)
├── domain/
│   ├── model/LogisticsModels.kt           # Modelos de domínio, veículos, SLA, ofertas e telemetria
│   └── algorithms/
│       ├── GeoUtils.kt                    # Haversine, azimute, distância à polilinha e interpolação
│       ├── OfflineRoadRouter.kt           # Grafo viário local e busca A* multiobjetivo
│       ├── RouteOptimizer.kt              # Nearest-Neighbor, 2-Opt com precedência e enriquecimento OSRM
│       └── DispatchMatchingEngine.kt      # Motor multifator (0–100 pts) e auto-despacho ótimo
├── data/
│   ├── local/                             # Entidades, DAO e banco Room
│   ├── remote/OsrmRoutingApi.kt           # Cliente gratuito da API pública OSRM
│   ├── offline/OfflineMapTileEngine.kt    # Cache de tiles OSM/ArcGIS + renderizador vetorial offline
│   ├── location/LiveLocationTracker.kt    # GPS em tempo real via FusedLocationProviderClient
│   ├── preferences/AppPreferences.kt      # Preferências persistidas com DataStore
│   └── repository/LogisticsRepository.kt  # Repositório único e massa inicial de demonstração
└── ui/
    ├── LogisticsViewModel.kt              # Estado reativo, loops de simulação e coordenação de dados
    ├── components/OsmdroidRouteMap.kt     # Mapa OSMDroid, polilinhas e marcadores (Partida, Veículo, Destino)
    ├── screens/
    │   ├── MapTrackingScreen.kt           # Mapa principal, overlay Uber/99, barra ETA, custo estimado e cancelamento
    │   ├── DispatchBrokerageScreen.kt     # Fila de intermediação e ranqueamento
    │   ├── RouteOptimizerScreen.kt        # Comparativo de eficiência 2-Opt vs FIFO
    │   └── OfflineMapsScreen.kt           # Gerenciador de pacotes regionais offline
    └── theme/                             # Paleta limpa Uber/99, formas e tipografia (Space Grotesk / Plus Jakarta / JetBrains Mono)
```

### Executando os Testes Unitários
Os algoritmos de roteamento A\*, precedência do 2-Opt e ranqueamento da intermediação possuem cobertura automatizada em `app/src/test/java/com/example/LogisticsAlgorithmsTest.kt`:

```bash
gradle :app:testDebugUnitTest --tests "com.example.LogisticsAlgorithmsTest"
```
