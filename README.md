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

### Mapa ao Vivo e Sobreposição Minimalista (`MapTrackingScreen` & `OsmdroidRouteMap`)
- **Visualização em tela cheia** usando `OSMDroid` com tiles gratuitos de ruas, bordas finas (`1.dp`) de alto contraste sem sombras pesadas e **cápsula vertical consolidada** de zoom (`+` / `−`) e centralização, deixando o mapa e os artefatos da rota em primeiro plano.
- **Marcadores customizados no mapa (`OsmdroidRouteMap`)**:
  - **Ponto de Partida (`PARTIDA`)**: pino verde esmeralda com anel concêntrico de origem que permanece ancorado no local inicial da entrega mesmo após a coleta (conectado ao veículo por linha tracejada de trecho concluído).
  - **Localização Atual do Veículo**: marcador direcional com aura GPS (azul em rota / vermelho em desvio), cone frontal de direção rotacionado pelo azimute em tempo real e silhueta superior específica do veículo (`Moto Express`, `Bike Cargo`, `Fiorino Utilitário` ou `Van Refrigerada`).
  - **Destino Final (`DESTINO`)**: pino escuro minimalista com bandeira quadriculada de chegada, enquanto nós do grafo A* e outros entregadores usam marcação discreta para máxima legibilidade da rota ativa.
- **Sobreposição inferior compacta** (`delivery_bottom_overlay`) com borda fina e altura enxuta contendo:
  - **Indicador animado com pulsação contínua** (`AnimatedStatusBeacon`: halo expansivo com fade + núcleo pulsante) sinalizando rastreamento ativo em tempo real.
  - **Transições suaves** (`AnimatedContent` e `animateColorAsState`) para mudança de status (*A caminho da coleta*, *Em trânsito para entrega*, *Recalculando trajeto*, *Entregas concluídas*).
  - **ETA em destaque** com tempo restante em minutos e horário previsto de chegada (`Chegada HH:mm`).
  - **Barra de progresso visual dinâmica baseada no ETA** (`DeliveryJourneyProgressBar`): exibe percentual concluído do trajeto e ETA total restante em tempo real até atingir `100%` na entrega final.
  - **Custo estimado da entrega baseado na distância da rota**: linha direta e limpa mostrando a distância da rota atual (`km`/`mi`) e o custo estimado, recalculado automaticamente sempre que o trajeto muda.
  - **Cartão do motorista** com iniciais, nome completo, nota (`★`), código do veículo, distância até a próxima parada e ação rápida (`Coletar` / `Entregar`).
  - **Menu discreto de opções (`⋮`)** dentro da sobreposição com troca de motorista, alternância do painel de testes em tempo real (*"Testes em tempo real"*), **Chat Operacional Motorista–Central** e opção **"Cancelar entrega"** protegida por diálogo de confirmação (`AlertDialog`), evitando cliques acidentais e devolvendo o pedido à fila de intermediação.
- **Filtro Ativo Anti-Salto GPS ao Vivo (`LiveLocationTracker.evaluateGpsReading`)**:
  - Valida precisão horizontal (`<= 150 m`), coordenadas finitas na Terra e velocidade aparente (`<= 180 km/h`) diretamente no fluxo real de GPS antes de atualizar a polilinha ou disparar falsos desvios, contabilizando saltos bloqueados na telemetria.
- **Comprovante Digital de Entrega — POD (`ProofOfDeliverySheet`)**:
  - Ao concluir uma parada de entrega no mapa, abre-se uma folha modal com captura opcional de foto via **Android Photo Picker** (zero permissões extras de armazenamento), **canvas de assinatura vetorial**, nome do recebedor e persistência local no **Room** (`ProofOfDeliveryEntity`) + sincronização na nuvem.

### Intermediação de Pedidos (`DispatchBrokerageScreen`)
- Fila de pedidos pendentes no formato de cartões de oferta limpos (valor convertido na moeda regional, urgência, pontuação de match `%` e conector vertical **Coleta `●` → Entrega `■`**).
- **Auto-Despacho Guloso em 1 toque**: distribui os pedidos pendentes em ordem de prioridade respeitando a capacidade restante (`kg`) simulada na rodada e selecionando o maior score por etapa.
- **Divulgação progressiva**: expansor *"Ver score do algoritmo e opções"* exibindo o detalhamento completo dos critérios (`Proximidade`, `Lote`, `Carga`, `Offline`) e candidatos alternativos.
- **Criação de novos pedidos** via bottom sheet com escolha de hubs de coleta/entrega, peso e nível de SLA (`Padrão`, `Expresso`, `Crítico SLA`).

### Otimizador de Rotas (`RouteOptimizerScreen`)
- Seletor de critério de roteamento: **Mais Rápida**, **Mais Curta** ou **Econômica**.
- Alternador da busca local **2-Opt + Prioridade SLA** para comparar em tempo real a rota otimizada contra a ordem simples de chegada (FIFO).
- Cartão de eficiência exibindo distância total na unidade regional (`km` ou `mi`), tempo estimado, economia acumulada, percentual de ganho e `kg` de CO₂ evitados.
- Linha do tempo vertical das paradas com ETA acumulado no fuso horário configurado, resumo das vias e selo de cobertura offline.

### Mapas Offline, Pré-Carregamento Preditivo e Preferências Regionais (`OfflineMapsScreen`)
- Gerenciador de pacotes regionais metropolitanos (*Centro & Paulista*, *Zona Sul & Berrini*, *Zona Oeste & Marginal*, *Corredor Anchieta & ABC*, *Zona Leste & Guarulhos*).
- **Pré-carregamento Preditivo do Corredor da Rota (`prefetchCorridorTiles`)**: ao confirmar ou recalcular uma corrida ativa online, baixa em segundo plano até `180` tiles ao longo da polilinha da rota nos zooms `13..15` (respeitando o teto de `2.500` tiles), protegendo a visualização antes de túneis ou áreas sem sinal.
- Download real de tiles raster em disco com barra de progresso, contagem de tiles e tamanho em `MB` persistidos no **Room**.
- Interruptor **Forçar Modo Offline** (corta chamadas externas e comprova operação 100% local) e **Modo Noturno**.
- **Configuração Multi-Região e Multi-Fuso (`RegionSettings` + `AppPreferences`)**: escolha persistida em `DataStore` para unidade de distância (`km` / `mi`), moeda (`BRL R$` / `USD $` / `EUR €`), fuso horário dos relógios de ETA (`America/Sao_Paulo`, `America/New_York`, `Europe/Lisbon`, `UTC`) e multiplicador tarifário regional (`0.7x` a `2.0x`).

### Modo de Teste Local Imediato, Chat Operacional e Conta Google (`MainActivity`, `CloudFleetRepository` & `AuthScreen`)
- **Entrada Direta sem Bloqueio de Autenticação**: o aplicativo abre diretamente no painel operacional (`MapTrackingScreen`) com persistência completa no **Room** e canal local de mensagens no chat operacional (`localOpsMessagesFlow`), permitindo testar todas as telas, simulações em tempo real, despacho e histórico sem exigir login Google prévio.
- **Login Opcional com Google via Jetpack Credential Manager**: quando o operador desejar sincronizar com a nuvem, o botão **"Conectar conta Google"** (disponível no menu `⋮` do mapa e no cabeçalho do Chat Operacional) abre a tela `AuthScreen` de forma não bloqueante usando `GetSignInWithGoogleOption` conectado ao Firebase Authentication.
- **Sincronização Segura em Tempo Real com Firebase Firestore**: todas as leituras e gravações no Firestore permanecem estritamente protegidas atrás de uma sessão Google autenticada (`currentUserId != null`), espelhando unidades da frota (`fleet_units`), pedidos (`dispatch_sync`) e mensagens (`ops_messages`) sob regras por usuário (`users/{userId}/...`).
- **Chat Operacional Motorista ↔ Central (`OperationalChatSheet`)**: modal em tempo real com alternância de papel (`Motorista` / `Central`), respostas rápidas pré-configuradas (em memória no modo de teste local ou em nuvem quando conectado) e troca de conta / logout.

### Histórico de Viagens e Dashboard Analítico (`TripHistoryScreen`, `TripDashboardCharts` & `TripHistoryAnalytics`)
- **Aba dedicada `Histórico`** na navegação principal (`NavigationBar` e `NavigationRail`) listando todas as entregas concluídas em ordem cronológica decrescente.
- **Filtros por Período e Entregador**: seletores táteis (`>= 48.dp`) para `Tudo`, `Hoje`, `7 dias` e `30 dias`, além de filtro rápido para a unidade ativa (*"Só {Motorista}"*) e estado vazio com atalho para limpar filtros.
- **Seção Resumo do Dashboard (`TripDashboardSummarySection`)** em layout adaptativo (lado a lado em telas médias/expandidas e empilhado no celular) com:
  - **KPIs Totais**: *Entregas*, *Distância* e *Custo Total* adaptados à unidade e moeda regionais.
  - **Gráfico de Taxa de Sucesso (`DeliverySuccessRatePanel`)**: gráfico Donut estilo Recharts em `Canvas` animado exibindo o percentual de cumprimento do SLA (`No prazo` vs `Acima do SLA`) com contagem na legenda.
  - **Gráfico de Tempo Médio de Entrega (`AverageDeliveryTimePanel`)**: gráfico cartesiano de área + linha suave estilo Recharts com grade tracejada (`CartesianGrid`), eixo vertical em minutos, linha de referência da meta SLA e **Tooltip interativo ao toque** mostrando data, minutos médios, volume e custo do dia.
- **Cartões Expansíveis por Viagem**: exibem código, cliente, data/hora de conclusão no fuso configurado, duração (`min`), status SLA, resumo do trajeto percorrido, motorista/veículo, selo de comprovante POD e detalhamento completo de coleta, destino, peso e SLA.

---

## 2. Arquitetura e Tecnologias

- **Linguagem & UI**: Kotlin, Jetpack Compose, Material Design 3, Edge-to-Edge com `NavigationBar` (compacto) e `NavigationRail` (telas médias/expandidas).
- **Arquitetura**: MVVM (`LogisticsViewModel` + `StateFlow`) com camada de domínio pura (`domain/model`, `domain/algorithms`) separada da camada de dados (`data/local`, `data/remote`, `data/offline`, `data/location`, `data/preferences`).
- **Persistência Local e Nuvem**: Room Database (`DeliveryOrderEntity`, `CourierEntity`, `OfflineRegionEntity`, `ProofOfDeliveryEntity` — **versão 4**, incluindo `completedAtMs`, `routeSummary`, `routeDistanceKm`, `finalCostBrl` e `deliveryDurationMin`) + Jetpack DataStore (`AppPreferences`) + Firebase Firestore & Firebase Auth (`CloudFleetRepository`).
- **Localização Real**: Google Play Services `FusedLocationProviderClient` (`LiveLocationTracker`) com fluxo de permissão em tempo de execução (`ACCESS_FINE_LOCATION` / `ACCESS_COARSE_LOCATION`) e filtro anti-salto integrado.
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

**Auto-Despacho Guloso (`computeAutoDispatchPlan`)**:
1. Ordena os pedidos pendentes por $\text{peso}_{\text{urgência}}$ decrescente e depois por valor (`payoutBrl`) decrescente.
2. Para cada pedido, filtra entregadores disponíveis cuja carga acumulada projetada respeita `maxWeightKg`, recalcula `scorePair` usando a carga simulada atualizada da rodada e os pedidos já alocados, e atribui heuristicamente ao candidato de maior pontuação.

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
├── MainActivity.kt                        # Gate de autenticação Google + navegação adaptativa (NavigationBar / NavigationRail)
├── domain/
│   ├── model/LogisticsModels.kt           # Modelos de domínio, veículos, SLA, POD, configurações regionais e telemetria
│   └── algorithms/
│       ├── GeoUtils.kt                    # Haversine, azimute, distância à polilinha e interpolação
│       ├── OfflineRoadRouter.kt           # Grafo viário local e busca A* multiobjetivo
│       ├── RouteOptimizer.kt              # Nearest-Neighbor, 2-Opt com precedência e enriquecimento OSRM
│       ├── DispatchMatchingEngine.kt      # Motor multifator (0–100 pts) e auto-despacho guloso
│       ├── TripHistoryAnalytics.kt        # Agregação temporal, série diária e métricas de viagens concluídas
│       └── RegionFormatters.kt            # Formatação de distância (km/mi), moeda (BRL/USD/EUR), tarifa e fusos horários
├── data/
│   ├── local/                             # Entidades (incluindo POD e histórico de viagens), DAO e banco Room v4
│   ├── remote/
│   │   ├── OsrmRoutingApi.kt              # Cliente gratuito da API pública OSRM
│   │   ├── CloudFleetRepository.kt        # Sincronização Firestore em tempo real (frota, pedidos e chat operacional)
│   │   └── FirestoreErrorHandler.kt       # Log estruturado de diagnóstico Firestore
│   ├── offline/OfflineMapTileEngine.kt    # Cache de tiles, pré-carregamento de corredor e renderizador vetorial offline
│   ├── location/LiveLocationTracker.kt    # GPS em tempo real via FusedLocationProviderClient + filtro anti-salto
│   ├── preferences/AppPreferences.kt      # Preferências e parâmetros regionais persistidos com DataStore
│   └── repository/LogisticsRepository.kt  # Repositório único, idempotência, PODs e massa inicial (incl. histórico)
└── ui/
    ├── LogisticsUiState.kt                # Modelo imutável de estado da UI (incl. completedTrips)
    ├── LogisticsViewModel.kt              # Estado reativo, conclusão unificada com nuvem/histórico, filtro GPS e loops
    ├── components/
    │   ├── OsmdroidRouteMap.kt            # Mapa OSMDroid com cache de Bitmaps/ícones, polilinhas e marcadores
    │   ├── TripDashboardCharts.kt         # Gráficos Donut (Taxa de Sucesso) e Área/Linha (Tempo Médio) em Compose Canvas
    │   ├── ProofOfDeliverySheet.kt        # Modal de POD com Photo Picker sem permissões extras + canvas de assinatura
    │   └── OperationalChatSheet.kt        # Chat operacional em tempo real Motorista ↔ Central
    ├── screens/
    │   ├── AuthScreen.kt                  # Login Google via Jetpack Credential Manager
    │   ├── MapTrackingScreen.kt           # Mapa principal, overlay Uber/99, barra ETA, custo estimado, POD e cancelamento
    │   ├── DispatchBrokerageScreen.kt     # Fila de intermediação e criação validada de pedidos (0,5..1200 kg)
    │   ├── RouteOptimizerScreen.kt        # Comparativo de eficiência 2-Opt vs FIFO multi-unidade/multi-fuso
    │   ├── TripHistoryScreen.kt           # Histórico de viagens concluídas, dashboard de sucesso/tempo e custos
    │   └── OfflineMapsScreen.kt           # Pacotes regionais offline + configurações regionais (unidade, moeda, fuso, tarifa)
    └── theme/                             # Paleta minimalista de alto contraste, formas e tipografia

app/src/test/java/com/example/
├── LogisticsAlgorithmsTest.kt             # Testes unitários base (A*, 2-Opt, Matching)
├── GeoUtilsSimulationsTest.kt             # 160 simulações (geometria, desvios, saltos GPS)
├── OfflineRoadRouterSimulationsTest.kt    # 600 simulações (grafo A*, 380 pares de hubs, limites de velocidade e fronteiras)
├── RouteOptimizerSimulationsTest.kt       # 151 simulações (2-Opt estocástico, falhas e custo dinâmico)
├── DispatchMatchingEngineSimulationsTest.kt # 146 simulações (despacho, sobrecarga sem bloqueio e sinergia)
├── MapEngineAndNetworkSimulationsTest.kt  # 180 simulações (tiles offline, corredor preditivo, OSRM, limites de payload)
├── DataAndSecuritySimulationsTest.kt      # 130 simulações (persistência Room, enums, entradas adversariais)
├── TelemetryAndFeaturesSimulationsTest.kt # 190 simulações (filtro GPS ao vivo, POD, região/fuso, sanitização e ETA)
├── TripHistorySimulationsTest.kt          # 120 simulações (filtros temporais, métricas, Room v3 e tendência diária)
└── UsabilityAndCujAuditTest.kt            # Auditoria de jornadas ponta a ponta (CUJs) e usabilidade Material 3
```

### Executando os Testes e Simulações

Para rodar toda a suíte de **1.677 simulações** automatizadas (8 áreas com >100 simulações cada) junto aos testes algorítmicos base e à auditoria de usabilidade/CUJs:

```bash
gradle :app:testDebugUnitTest --tests "com.example.*SimulationsTest" --tests "com.example.LogisticsAlgorithmsTest" --tests "com.example.UsabilityAndCujAuditTest" --tests "com.example.ExampleUnitTest"
```
Para validar as regras de segurança do Firestore localmente contra o emulador:

```bash
FIRESTORE_EMULATOR_HOST="127.0.0.1:8085" node --test firestore.test.js
# ou via script em package.json (com emulador em lote):
npm run test:rules
```

---

## 7. Auditoria de Falhas, Segurança, Simulações por Área e Melhorias Futuras

Uma auditoria integral de todo o código-fonte identificou pontos críticos de borda geométrica, resiliência de rede/armazenamento, validação de entrada e oportunidades de evolução funcional.

### 7.1 Melhorias e Blindagens Implementadas no Código

1. **Validação Geoespacial e Proteção Numérica (`GeoUtils.kt`)**:
   - Criação de `isValidCoordinate(lat, lon)` filtrando `NaN`, `±Infinity` e coordenadas fora de `[-90, 90] x [-180, 180]`.
   - Clampeamento de `a` no intervalo `[0.0, 1.0]` na fórmula de Haversine para impedir `NaN` numérico em raízes quadradas por imprecisão de ponto flutuante em pontos antípodas ou idênticos.
   - Retornos seguros em `bearingDegrees`, `minDistanceToPolylineMeters` e `interpolateAlongPolyline` diante de entradas degeneradas ou polilinhas vazias.

2. **Resiliência do Cliente OSRM (`OsrmRoutingApi.kt`)**:
   - Validação prévia das coordenadas antes de disparar requisições HTTP externas.
   - Chaveamento determinístico do cache com `Locale.US` e limite máximo em memória (`256` entradas com remoção FIFO) para evitar crescimento descontrolado de RAM.
   - Limite de leitura de payload de resposta (`2 MB`) e validação estrita no `parseOsrmResponse` descartando distâncias não finitas e coordenadas GeoJSON inválidas ou vazias.

3. **Confinamento de Diretório, Limites de Pacote e Verificação de Tiles (`OfflineMapTileEngine.kt`)**:
   - `isValidTileCoord` restringe níveis de zoom (`0..20`) e índices `x/y` dentro de `[0, 2^z)`.
   - `resolveConfinedTileFile` verifica o caminho canônico para garantir que gravações e leituras permaneçam estritamente confinadas dentro da pasta de cache do aplicativo.
   - `enumerateTilesForRegion` limita downloads em lote a `2.500` tiles por operação para evitar esgotamento de disco e banda.
   - `isValidRasterTileBytes` confere os cabeçalhos binários reais de **PNG**, **JPEG** ou **WebP** (e limite de `2 MB`), impedindo que páginas HTML de erro ou arquivos adulterados sejam salvos como mapas válidos.

4. **Resiliência de Banco Room e Modelos (`LogisticsEntities.kt`)**:
   - Mapeamento tolerante a falhas de `OrderUrgency`, `OrderStatus` e `VehicleType` via fallback seguro caso existam registros legados ou valores desconhecidos no banco local.
   - Uso consistente de consultas parametrizadas no `LogisticsDao`, preservando textos literais com apóstrofos, acentos ou caracteres especiais sem corrupção de dados.

5. **Justiça de Despacho e Custos Seguros (`DispatchMatchingEngine.kt` & `RouteOptimizer.kt`)**:
   - Garantia de que entregadores sem capacidade disponível (`capacityFitScore == 0`) nunca recebam recomendação automática (`isRecommended = false`) nem vençam o auto-despacho.
   - Sinergia de agrupamento aprimorada para avaliar a média das distâncias entre origens e destinos (evitando falsos bônus quando apenas a coleta ou apenas a entrega coincide).
   - Guardas contra pesos negativos/`NaN` e contra distâncias inválidas em `estimateDeliveryCostBrl`.

6. **Sanitização de Pedidos e Detecção de Saltos GPS (`LogisticsViewModel.kt`)**:
   - `sanitizeClientName` remove caracteres de controle e limita nomes de clientes a 60 caracteres; `sanitizeWeightKg` mantém o peso dentro de `0.5 kg .. 1200.0 kg`.
   - `computeEtaProgressFraction` assegura monotonicidade e limites em `[0.0, 1.0]` na barra de progresso da entrega.
   - `isPlausibleGpsJump` detecta saltos irreais de telemetria (`> 180 km/h` entre leituras consecutivas) para prevenir teletransportes de GPS.

### 7.2 Cobertura das Simulações Executadas (Mínimo >100 por Área)

| Área do Código | Arquivo de Teste | Qtd. de Simulações | Cenários Cobertos (Falhas, Segurança e Funcionalidades) |
| :--- | :--- | :---: | :--- |
| **Geometria & Polilinhas** | `GeoUtilsSimulationsTest.kt` | **160** | Antípodas, `NaN`/`Infinity`, coordenadas fora da Terra, azimute `0..360°`, desvios `> 180 m`, interpolação de `0..1` e checagem de saltos |
| **Roteador Viário Offline (A\*)** | `OfflineRoadRouterSimulationsTest.kt` | **600** | Conectividade completa de todos os 380 pares entre os 20 nós, soma de duração por velocidade das arestas, monotonicidade e fronteiras |
| **Otimizador 2-Opt & Custos** | `RouteOptimizerSimulationsTest.kt` | **151** | 120 cenários estocásticos multi-pedidos validando precedência coleta→entrega, pedidos vazios/concluídos e custo dinâmico por veículo |
| **Motor de Intermediação** | `DispatchMatchingEngineSimulationsTest.kt` | **146** | 100 cenários estocásticos de frota, recomendação para o melhor candidato com capacidade real (`capacityFitScore > 0`), pesos inválidos e sinergia |
| **Mapas Offline & Rede OSRM** | `MapEngineAndNetworkSimulationsTest.kt` | **180** | Conversões Slippy Map (`z=0..18`), confinamento de caminhos, pré-carregamento de corredor (`13..15`), teto (`2.500` tiles), PNG/JPEG/WebP e OSRM |
| **Persistência Room & Modelos** | `DataAndSecuritySimulationsTest.kt` | **130** | Round-trip de textos adversariais, resiliência a enums corrompidos, serialização CSV da frota e pacotes de região offline |
| **Telemetria, Overlay, POD & Região** | `TelemetryAndFeaturesSimulationsTest.kt` | **190** | Filtro GPS ao vivo (`180 km/h`, precisão `150 m`), POD Room, formatação regional (`km/mi`, `BRL/USD/EUR`, fusos), sanitização e ETA |
| **Histórico de Viagens & Desempenho** | `TripHistorySimulationsTest.kt` | **120** | Filtros temporais (`Tudo/Hoje/7d/30d`), filtro por motorista, agregação diária, fallback de custo e Room v3 |
| **Usabilidade & Jornadas (CUJs)** | `UsabilityAndCujAuditTest.kt` | **4 suítes** | Fluxo completo criação→despacho→POD→histórico, capacidade, desvio + recálculo e auditoria de alvos `>= 48.dp`, `WindowInsets` e acessibilidade |
| **Regras Cloud (Emulador Firestore)** | `firestore.test.js` | **5** | Isolamento `users/{uid}`, máquina de estados (`isValidStatusTransition`), exigência de `pickupDone`/`dropoffDone`, limpeza no cancelamento e bloqueio de exclusão para `ENTREGUE` |
| **Total Geral** | **8 áreas + CUJs + Regras Firestore** | **1.686 verificações** | **100% aprovadas nas execuções locais (`gradle :app:testDebugUnitTest` e `node --test`)** |

### 7.3 Fases de Evolução Funcional e Verificações Concluídas

1. **Fase 1 — Filtro Ativo Anti-Salto no Fluxo de GPS ao Vivo (Implementado)**: `LiveLocationTracker.evaluateGpsReading` integrado ao coletor de `LogisticsViewModel` rejeita leituras com precisão `> 150 m`, coordenadas fora da Terra ou saltos `> 180 km/h` antes de atualizar a polilinha ou disparar falsos desvios.
2. **Fase 2 — Pré-Carregamento Preditivo do Corredor da Rota (Implementado)**: `OfflineMapTileEngine.enumerateTilesForCorridor` + `prefetchCorridorTiles` pré-carregam automaticamente em segundo plano até `180` tiles nos zooms `13..15` ao longo da rota ativa (dentro do limite máximo de `2.500` tiles).
3. **Fase 3 — Comprovante Digital de Entrega / POD (Implementado)**: `ProofOfDeliverySheet` permite anexar foto via Android Photo Picker (`PickVisualMedia`, sem permissões de leitura ampla) e capturar assinatura em `Canvas`, gravando em `proofs_of_delivery` no Room e sincronizando o resumo na nuvem.
4. **Fase 4 — Sincronização em Tempo Real da Frota e Chat Operacional (Implementado)**: `CloudFleetRepository`, `AuthScreen` (Google Sign-In via Jetpack Credential Manager) e `OperationalChatSheet` mantêm frota, despachos e mensagens rápidas motorista–central sincronizados em tempo real no Firebase Firestore com regras por proprietário (`firestore.rules`).
5. **Fase 5 — Suporte Multi-Fuso e Formatação Regional Configurável (Implementado)**: `RegionSettings`, `RegionFormatters` e `AppPreferences` (`DataStore`) parametrizam unidade (`km`/`mi`), moeda (`BRL`/`USD`/`EUR`), fuso horário dos horários previstos e multiplicador tarifário (`0.7x..2.0x`) em todo o aplicativo.
6. **Fase 6 — Histórico de Viagens, Checagem Profunda e Auditoria Integral de Usabilidade (Implementado)**:
   - Tela `TripHistoryScreen` + motor `TripHistoryAnalytics` com métricas agregadas, gráfico de tendência diária e cartões expansíveis persistidos no Room v3.
   - Checagem profunda ponta a ponta: unificação da conclusão automática da simulação com sincronização cloud e histórico, inclusão da origem na chave de cache OSRM pós-desvio (`buildPlanKey`), guarda de idempotência no despacho/conclusão, memoização de `Bitmap`s no `OsmdroidRouteMap` e validação inline de peso (`0.5..1200.0 kg`) sem permitir seleção de hub idêntico na coleta/entrega.
   - Auditoria de usabilidade Material 3: alvos de toque mínimos de `48.dp` em chips, botões de recálculo e seletores de velocidade; eliminação de chip sem ação em `OfflineMapsScreen`; teclado decimal no peso e suporte ao badge de pedidos no `NavigationRail`.
