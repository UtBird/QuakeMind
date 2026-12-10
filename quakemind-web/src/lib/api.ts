export const API_BASE_URL = process.env.NEXT_PUBLIC_API_URL || "http://127.0.0.1:8000";

export interface StatusResponse {
  status: string;
  modules: {
    nlp: boolean;
    risk: boolean;
    road_damage: boolean;
  };
}

export interface NLPResponse {
  kategori?: string;
  guven_skoru?: number;
  aciliyet?: number;
  konum_metin?: string | null;
  konum?: [number, number] | null;
  konum_adaylari?: string[];
  raw_tweet?: string;
  status?: string;
  reason?: string;
}

export interface RiskMapEvent {
  label: string;
  latitude: number;
  longitude: number;
  magnitude: number;
  timeLabel: string;
}

export interface RiskTechnicalQuake {
  time: string;
  place: string;
  magnitude: number;
  depth: number;
  distanceKm: number;
  latitude: number;
  longitude: number;
}

export interface RiskFaultLine {
  name: string;
  points: Array<{ latitude: number; longitude: number }>;
}

export interface RiskResponse {
  city: string;
  coordinates: { lat: number; lon: number };
  summary: string;
  riskScore: number;
  riskLevel: string;
  lastUpdate: string;
  nearbyFaults: string[];
  recentEvents: string[];
  factors: Record<string, number>;
  metrics: {
    shortRisk: number;
    longHazard: number;
    faultScore: number;
    faultDistanceKm: number;
    nearbyQuakeCount: number;
    maxMagnitude: number;
    averageDepth: number;
    heatSampleCount: number;
    totalFaultFeatures: number;
  };
  mapEvents: RiskMapEvent[];
  heatmapEvents: RiskMapEvent[];
  faultLines: RiskFaultLine[];
  technicalQuakes: RiskTechnicalQuake[];
  usedManualCoordinates: boolean;
  refreshMessage: string;
  source: string;
}

export interface FaultLinesResponse {
  faultLines: RiskFaultLine[];
  count: number;
}

export interface RoadDamageResponse {
  city: string;
  analysisId: string;
  damageRate: number;
  openRoads: number;
  blockedRoads: number;
  openRoadPct: number;
  blockedRoadPct: number;
  logLines: string[];
  recommendedAction: string;
  bounds: {
    west: number;
    south: number;
    east: number;
    north: number;
  };
  safeRoadSegments: number[][][];
  blockedRoadSegments: number[][][];
  satelliteSource: string;
  satelliteTileUrl: string;
  satelliteAttribution?: string;
  // J-18: bunlar artik B64 data URI degil, /api/road_damage/gorsel/{id}/{ad}
  // ikili endpoint'ine goreli URL (bkz. api.ts::getRoadDamageStatus, mutlak
  // URL'e API_BASE_URL ile cevrilir).
  imageOriginalUrl?: string;
  imageDamageOverlayUrl?: string;
  imageDamageMaskUrl?: string;
  imageRoadMaskUrl?: string;
  imageIntersectionUrl?: string;
  imageSegmentationOverlayUrl?: string;
}

export interface SOSAlert {
  id: string;
  latitude: number;
  longitude: number;
  accuracy?: number;
  message?: string;
  userId?: string;
  receivedAt: string;
  status?: "OPEN" | "EN_ROUTE" | "RESOLVED";
  urgency?: "HIGH" | "MEDIUM" | "CRITICAL";
  /** Diyagramlardaki pil durumu -- gercek donanim sensoru yok, temsili/
   * simule deger (bkz. rich_simulation.py::generate_incidents). */
  batteryPercent?: number | null;
  /** Diyagramlardaki haberlesme durumu -- sebeke normal mi (online), BLE
   * mesh rolesi uzerinden mi (mesh), yoksa hic ulasmiyor mu (offline). */
  commsStatus?: "online" | "mesh" | "offline" | null;
  /** Cihazin otonom guc modu -- pil %20'nin altina dustugunde ekran karartilir,
   * Edge AI uyutulur, GPS polling seyreltilir (akis diyagramindaki tasarruf dali). */
  powerMode?: "normal" | "tasarruf" | null;
  /** Enkaz altindaki cihazin akustik dongusu (100 dB araliklarla siren + mikrofon
   * dinleme) aktif mi. */
  sirenActive?: boolean | null;
  /** Tasarruf modunda seyreltilen GPS polling araligi (saniye). */
  gpsPollingSec?: number | null;
  /** BLE mesh fallback'inde gonderilen hafif JSON paketinin OLCULMUS byte
   * uzunlugu -- tahmin degil, orkestrator serilestirip olcuyor. */
  payloadBytes?: number | null;
  /** Ihbarin uretim kanali -- haritadaki pin standardini surer
   * (yolo=turuncu, nlp=sari, sos=kirmizi flasor). */
  channel?: "yolo" | "nlp" | "sos" | null;
}

export async function fetchServerStatus(): Promise<StatusResponse> {
  const res = await fetch(`${API_BASE_URL}/api/status`);
  if (!res.ok) throw new Error("API sunucusuna ulaşılamadı.");
  return res.json();
}

export async function analyzeNLP(text: string): Promise<NLPResponse> {
  const res = await fetch(`${API_BASE_URL}/api/nlp/analyze`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ text }),
  });
  if (!res.ok) throw new Error("NLP analizi başarısız oldu.");
  return res.json();
}

export async function predictRisk(city: string, manualLat?: number, manualLon?: number): Promise<RiskResponse> {
  const res = await fetch(`${API_BASE_URL}/api/risk/predict`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({
      city,
      manualLatitude: manualLat,
      manualLongitude: manualLon,
      refreshData: false,
    }),
  });
  if (!res.ok) {
    const detail = await res.json().catch(() => null);
    throw new Error(detail?.detail || "Deprem riski hesaplanamadı.");
  }
  return res.json();
}

export async function getFaultLines(): Promise<FaultLinesResponse> {
  const res = await fetch(`${API_BASE_URL}/api/risk/fault_lines`);
  if (!res.ok) throw new Error("Fay hattı verisi alınamadı.");
  return res.json();
}

export interface ObservatoryQuake {
  time: string;
  place: string;
  magnitude: number;
  depth: number | null;
  latitude: number;
  longitude: number;
  status: string;
}

export interface AllQuakesResponse {
  quakes: ObservatoryQuake[];
  totalMatched: number;
  returned: number;
  datasetStart: string;
  datasetEnd: string;
  datasetTotal: number;
}

export async function getAllQuakes(params: {
  minMagnitude?: number;
  startDate?: string;
  endDate?: string;
  limit?: number;
  sortBy?: "time" | "magnitude";
}): Promise<AllQuakesResponse> {
  const query = new URLSearchParams({
    minMagnitude: String(params.minMagnitude ?? 0),
    limit: String(params.limit ?? 500),
    sortBy: params.sortBy || "time",
  });
  if (params.startDate) query.set("startDate", params.startDate);
  if (params.endDate) query.set("endDate", params.endDate);

  const res = await fetch(`${API_BASE_URL}/api/risk/all_quakes?${query.toString()}`);
  if (!res.ok) {
    const detail = await res.json().catch(() => null);
    throw new Error(detail?.detail || "Deprem kataloğu alınamadı.");
  }
  return res.json();
}

export async function refreshLiveEarthquakeData(): Promise<{ message: string }> {
  const res = await fetch(`${API_BASE_URL}/api/risk/refresh_live_data`, { method: "POST" });
  if (!res.ok) {
    const detail = await res.json().catch(() => null);
    throw new Error(detail?.detail || "Canlı veri güncellenemedi.");
  }
  return res.json();
}

export type RoadDamageStatusResponse =
  | { analysisId: string; status: "queued"; progress?: number; progressMessage?: string | null }
  | { analysisId: string; status: "error"; error: string }
  | ({ analysisId: string; status: "done"; progress?: number } & RoadDamageResponse);

export interface RoadDamageProgress {
  percent: number;
  message: string | null;
}

// Kicks off a road-damage analysis job and returns immediately with a job id
// -- the backend runs the actual (CPU-bound, can take minutes) Segformer
// inference on a dedicated worker process, so this call no longer blocks on
// the full analysis. Poll with getRoadDamageStatus / pollRoadDamageStatus.
export async function analyzeRoadDamage(params: {
  city: string;
  latitude: number;
  longitude: number;
  source?: string;
  damageBooster?: number;
  threshold?: number;
  waybackId?: string;
  oamTileUrl?: string;
  useImagenetNorm?: boolean;
  postProcessLevel?: number;
  bbox?: [number, number, number, number]; // [west, south, east, north]
  networkType?: string; // "drive" (default, vehicle logistics) or "walk" (pedestrian evacuation)
}): Promise<{ analysisId: string; status: string }> {
  const res = await fetch(`${API_BASE_URL}/api/road_damage/analyze`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({
      city: params.city,
      latitude: params.latitude,
      longitude: params.longitude,
      source: params.source || "google",
      damageBooster: params.damageBooster || 3.5,
      threshold: params.threshold || 0.4,
      waybackId: params.waybackId,
      oamTileUrl: params.oamTileUrl,
      useImagenetNorm: params.useImagenetNorm ?? true,
      postProcessLevel: params.postProcessLevel ?? 2,
      bboxWest: params.bbox?.[0],
      bboxSouth: params.bbox?.[1],
      bboxEast: params.bbox?.[2],
      bboxNorth: params.bbox?.[3],
      networkType: params.networkType,
    }),
  });
  if (!res.ok) {
    const detail = await res.json().catch(() => null);
    throw new Error(detail?.detail || "Uydu yol hasar analizi başarısız.");
  }
  return res.json();
}

const ROAD_DAMAGE_IMAGE_URL_FIELDS = [
  "imageOriginalUrl",
  "imageDamageOverlayUrl",
  "imageDamageMaskUrl",
  "imageRoadMaskUrl",
  "imageIntersectionUrl",
  "imageSegmentationOverlayUrl",
] as const;

export async function getRoadDamageStatus(analysisId: string): Promise<RoadDamageStatusResponse> {
  const res = await fetch(`${API_BASE_URL}/api/road_damage/status/${analysisId}`);
  if (!res.ok) {
    const detail = await res.json().catch(() => null);
    throw new Error(detail?.detail || "Analiz durumu okunamadı.");
  }
  const data = await res.json();
  // J-18: backend goreli goruntu URL'leri dondurur (ör. "/api/road_damage/
  // image/<id>/original"); <img src> icin mutlak hale getir.
  if (data?.status === "done") {
    for (const field of ROAD_DAMAGE_IMAGE_URL_FIELDS) {
      if (typeof data[field] === "string" && data[field].startsWith("/")) {
        data[field] = `${API_BASE_URL}${data[field]}`;
      }
    }
  }
  return data;
}

// Polls getRoadDamageStatus until the job reaches "done" (resolves with the
// full result) or "error"/timeout/abort (rejects).
export async function pollRoadDamageStatus(
  analysisId: string,
  options: {
    intervalMs?: number;
    timeoutMs?: number;
    signal?: AbortSignal;
    onProgress?: (progress: RoadDamageProgress) => void;
  } = {}
): Promise<RoadDamageResponse> {
  const intervalMs = options.intervalMs ?? 3000;
  const timeoutMs = options.timeoutMs ?? 15 * 60 * 1000;
  const startedAt = Date.now();

  while (true) {
    if (options.signal?.aborted) {
      throw new Error("Analiz beklemesi iptal edildi.");
    }
    if (Date.now() - startedAt > timeoutMs) {
      throw new Error("Analiz zaman aşımına uğradı.");
    }

    const status = await getRoadDamageStatus(analysisId);
    if (status.status === "done") {
      const { status: _status, ...result } = status;
      return result as RoadDamageResponse;
    }
    if (status.status === "error") {
      throw new Error(status.error || "Analiz başarısız oldu.");
    }
    options.onProgress?.({
      percent: status.progress ?? 0,
      message: status.progressMessage ?? null,
    });

    await new Promise<void>((resolve, reject) => {
      const timer = setTimeout(resolve, intervalMs);
      options.signal?.addEventListener(
        "abort",
        () => {
          clearTimeout(timer);
          reject(new Error("Analiz beklemesi iptal edildi."));
        },
        { once: true }
      );
    });
  }
}

export async function reportRoadBlockage(
  startLat: number,
  startLon: number,
  endLat: number,
  endLon: number,
  reason: string = "Uydu / İHA Tespitli Kapalı Yol",
  severity: string = "Ağır Hasarlı"
) {
  const res = await fetch(`${API_BASE_URL}/api/road_damage/report_blockage`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ startLat, startLon, endLat, endLon, reason, severity }),
  });
  if (!res.ok) throw new Error("Yol kapalılığı bildirimi başarısız.");
  return res.json();
}

export async function getNearestDebrisForTeams(lat: number, lon: number, limit: number = 5) {
  const res = await fetch(`${API_BASE_URL}/api/road_damage/nearest_debris?latitude=${lat}&longitude=${lon}&limit=${limit}`);
  if (!res.ok) throw new Error("En yakın enkaz noktaları okunamadı.");
  return res.json();
}

export interface RouteResult {
  routeCoords: [number, number][];
  distanceMeters: number;
}

export async function getRouteBetweenPoints(
  analysisId: string,
  start: { lat: number; lng: number },
  end: { lat: number; lng: number }
): Promise<RouteResult> {
  const res = await fetch(`${API_BASE_URL}/api/road_damage/route`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({
      analysisId,
      startLat: start.lat,
      startLon: start.lng,
      endLat: end.lat,
      endLon: end.lng,
    }),
  });
  if (!res.ok) {
    const detail = await res.json().catch(() => null);
    throw new Error(detail?.detail || "Rota hesaplanamadı.");
  }
  return res.json();
}

export interface AssemblyRecord {
  toplanma_alani: string;
  lat: number;
  lon: number;
  display_lat: number;
  display_lon: number;
  category: string;
  source: string;
  note: string;
  priority: number;
  distanceM?: number;
}

export interface AssemblyResponse {
  records: AssemblyRecord[];
  activeDataSource: string;
  osmError: string | null;
  nearest: AssemblyRecord | null;
  nearestAirM: number | null;
  routeCoords: [number, number][] | null;
  routeLengthM: number | null;
  routeError: string | null;
}

export async function getAssemblyAreas(params: {
  latitude: number;
  longitude: number;
  radiusKm?: number;
  includeCandidates?: boolean;
  dataSource?: "auto" | "local" | "online";
  allowOnlineFallback?: boolean;
}): Promise<AssemblyResponse> {
  const query = new URLSearchParams({
    latitude: String(params.latitude),
    longitude: String(params.longitude),
    radiusKm: String(params.radiusKm ?? 8),
    includeCandidates: String(params.includeCandidates ?? true),
    dataSource: params.dataSource || "auto",
    allowOnlineFallback: String(params.allowOnlineFallback ?? true),
  });
  const res = await fetch(`${API_BASE_URL}/api/road_damage/assembly?${query.toString()}`);
  if (!res.ok) {
    const detail = await res.json().catch(() => null);
    throw new Error(detail?.detail || "Toplanma alanları verisi alınamadı.");
  }
  return res.json();
}

export interface WaybackVersion {
  date: string;
  id: string;
  label: string;
}

export async function getWaybackVersions(): Promise<WaybackVersion[]> {
  const res = await fetch(`${API_BASE_URL}/api/road_damage/wayback_versions`);
  if (!res.ok) throw new Error("Esri Wayback sürümleri alınamadı.");
  const data = await res.json();
  return data.versions || [];
}

export interface OamImage {
  id: string;
  title: string;
  provider: string;
  date: string;
  tms_url: string;
  bbox?: number[];
}

export async function searchOamImages(params: {
  latitude: number;
  longitude: number;
  dateStart?: string;
  dateEnd?: string;
}): Promise<OamImage[]> {
  const query = new URLSearchParams({
    latitude: String(params.latitude),
    longitude: String(params.longitude),
  });
  if (params.dateStart) query.set("dateStart", params.dateStart);
  if (params.dateEnd) query.set("dateEnd", params.dateEnd);

  const res = await fetch(`${API_BASE_URL}/api/road_damage/oam_search?${query.toString()}`);
  if (!res.ok) throw new Error("OpenAerialMap görüntüleri aranamadı.");
  const data = await res.json();
  return data.images || [];
}

export async function sendSOSAlert(payload: {
  latitude: number;
  longitude: number;
  message?: string;
  userId?: string;
}): Promise<SOSAlert> {
  const res = await fetch(`${API_BASE_URL}/api/sos/alert`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify(payload),
  });
  if (!res.ok) throw new Error("SOS uyarısı gönderilemedi.");
  return res.json();
}

export async function getSOSAlerts(): Promise<{ alerts: SOSAlert[]; totalAlerts: number }> {
  const res = await fetch(`${API_BASE_URL}/api/sos/alerts`);
  if (!res.ok) throw new Error("SOS kayıtları çekilemedi.");
  return res.json();
}

export interface TeamClaim {
  targetId: string;
  teamId: string;
  targetType: string;
  lat: number;
  lon: number;
  status: "active" | "completed";
  claimedAt: string;
  routeCoords?: [number, number][];
  distanceMeters?: number;
  assumedSpeedKmh?: number;
  startedAt?: string;
  /** "Biz olmasaydik nereden giderdi" -- naif ajanin (kapanmalari bilmeden)
   * FIILEN yurudugu rota, bizim rotamizla karsilastirmali gostermek icin. */
  naiveRouteCoords?: [number, number][] | null;
  naiveDistanceMeters?: number | null;
  naiveReachable?: boolean | null;
}

export async function getTeamClaims(): Promise<{ claims: TeamClaim[]; totalClaims: number }> {
  const res = await fetch(`${API_BASE_URL}/api/team/claims`);
  if (!res.ok) throw new Error("Ekip claim'leri çekilemedi.");
  return res.json();
}

export async function claimTeamTarget(payload: {
  teamId: string;
  targetId: string;
  targetType: string;
  lat: number;
  lon: number;
}): Promise<TeamClaim> {
  const res = await fetch(`${API_BASE_URL}/api/team/claim`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify(payload),
  });
  if (!res.ok) {
    const detail = await res.json().catch(() => null);
    throw new Error(detail?.detail || "Ekip ataması başarısız.");
  }
  return res.json();
}

export async function releaseTeamClaim(targetId: string): Promise<TeamClaim> {
  const res = await fetch(`${API_BASE_URL}/api/team/claim/${targetId}/release`, {
    method: "POST",
  });
  if (!res.ok) {
    const detail = await res.json().catch(() => null);
    throw new Error(detail?.detail || "Ekip görevi kapatılamadı.");
  }
  return res.json();
}

export async function updateSOSAlertStatus(
  id: string,
  status: "OPEN" | "EN_ROUTE" | "RESOLVED"
): Promise<SOSAlert> {
  const res = await fetch(`${API_BASE_URL}/api/sos/alert/${id}/status`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ status }),
  });
  if (!res.ok) {
    const detail = await res.json().catch(() => null);
    throw new Error(detail?.detail || "SOS durumu güncellenemedi.");
  }
  return res.json();
}

/** /recent artik SADECE hafif ozet doner -- agir segment dizileri
 *  getRoadDamageSegments ile analiz basina BIR KEZ cekilir. Sebep: bir
 *  bolgenin tam yol agi 2,1 MB JSON eder; dokuz bolgeli senaryoda /recent
 *  her 20 saniyede ~19 MB gonderiyordu ve cagiranlarin hepsi bu verinin
 *  neredeyse tamamini atiyordu (yalnizca "kume degisti mi" imzasina
 *  bakiliyordu). */
export interface RecentRoadDamageAnalysis {
  analysisId: string;
  createdAt: number;
  bounds: { west: number; south: number; east: number; north: number } | null;
  safeSegmentCount: number;
  blockedSegmentCount: number;
}

export interface RoadDamageSegments {
  analysisId: string;
  bounds: { west: number; south: number; east: number; north: number } | null;
  safeRoadSegments: [number, number][][];
  blockedRoadSegments: [number, number][][];
}

export async function getRecentRoadDamage(minutes: number = 60): Promise<{ analyses: RecentRoadDamageAnalysis[] }> {
  const res = await fetch(`${API_BASE_URL}/api/road_damage/recent?minutes=${minutes}`);
  if (!res.ok) throw new Error("Güncel yol hasarı analizleri çekilemedi.");
  return res.json();
}

/** Bir analizin segmentleri uretildikten sonra ASLA degismez, bu yuzden
 *  sonuc sekmede kalici olarak onbelleklenir; ayni analizi birden fazla
 *  sayfa/bilesen isterse (harita, komuta paneli, tahliye haritasi) ag
 *  istegi yalnizca BIR kez yapilir. Ucus halindeki istek de paylasilir. */
const roadDamageSegmentsCache = new Map<string, Promise<RoadDamageSegments>>();

export function getRoadDamageSegments(analysisId: string): Promise<RoadDamageSegments> {
  const cached = roadDamageSegmentsCache.get(analysisId);
  if (cached) return cached;

  const request = fetch(`${API_BASE_URL}/api/road_damage/segments/${analysisId}`)
    .then((res) => {
      if (!res.ok) throw new Error("Yol segmentleri çekilemedi.");
      return res.json() as Promise<RoadDamageSegments>;
    })
    .catch((err) => {
      // Basarisiz istek onbellekte kalirsa analiz bir daha HIC cekilemez.
      roadDamageSegmentsCache.delete(analysisId);
      throw err;
    });

  roadDamageSegmentsCache.set(analysisId, request);
  return request;
}

export interface CameraDetection {
  label: string;
  confidence: number;
  model: string;
  box: number[];
  severity: "CRITICAL" | "SAFE";
}

export interface CameraAnalysisResponse {
  status: "CRITICAL_EVACUATE" | "SAFE_SURFACE";
  modelType: string;
  activeModels: string[];
  detections: CameraDetection[];
  annotatedImage?: string | null;
  advice: string;
  timestamp: string;
}

export async function analyzeCameraFrame(
  modelType: string = "hybrid",
  imageBase64?: string,
  latitude?: number,
  longitude?: number
): Promise<CameraAnalysisResponse> {
  const res = await fetch(`${API_BASE_URL}/api/camera/analyze`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ modelType, imageBase64, latitude, longitude }),
  });
  if (!res.ok) throw new Error("Kamera analizi başarısız.");
  return res.json();
}

export interface DebrisReport {
  id: string;
  latitude: number;
  longitude: number;
  status: string;
  severity: "CRITICAL" | "SAFE";
  detectionCount: number;
  topLabel: string | null;
  receivedAt: string;
}

export async function getDebrisReports(): Promise<{ reports: DebrisReport[]; totalReports: number }> {
  const res = await fetch(`${API_BASE_URL}/api/camera/reports`);
  if (!res.ok) throw new Error("Enkaz/çatlak raporları çekilemedi.");
  return res.json();
}

export interface NLPLocation {
  id: string;
  latitude: number;
  longitude: number;
  konumMetin: string | null;
  kategori: string | null;
  aciliyet: number | null;
  sourceText: string;
  receivedAt: string;
}

export async function getNlpLocations(): Promise<{ locations: NLPLocation[]; totalLocations: number }> {
  const res = await fetch(`${API_BASE_URL}/api/nlp/locations`);
  if (!res.ok) throw new Error("NLP konum çıkarımları çekilemedi.");
  return res.json();
}

export interface EvacuationAssemblyRecord {
  toplanma_alani?: string;
  name?: string;
  il?: string;
  ilce?: string;
  mahalle?: string;
  lat: number;
  lon: number;
  display_lat?: number;
  display_lon?: number;
  category?: string;
  priority?: number;
  source?: string;
  capacity?: string;
  status?: string;
  dist_m?: number;
}

export interface EvacuationAssemblyResponse {
  records: EvacuationAssemblyRecord[];
  activeDataSource: string;
  osmError?: string | null;
  nearest?: EvacuationAssemblyRecord | null;
  nearestAirM?: number | null;
  routeCoords?: [number, number][] | null;
  routeLengthM?: number | null;
  routeError?: string | null;
}

export async function getEvacuationAssemblyData(
  latitude: number,
  longitude: number,
  radiusKm: number = 8.0
): Promise<EvacuationAssemblyResponse> {
  const res = await fetch(
    `${API_BASE_URL}/api/road_damage/assembly?latitude=${latitude}&longitude=${longitude}&radiusKm=${radiusKm}`
  );
  if (!res.ok) throw new Error("Tahliye toplanma alanları ve rota alınamadı.");
  return res.json();
}

export interface CustomRouteResponse {
  start: [number, number];
  destination: [number, number];
  routeCoords: [number, number][];
  routeLengthM: number;
  estWalkMinutes: number;
  routeError?: string | null;
}

export async function calculateCustomRoute(
  startLat: number,
  startLon: number,
  destLat: number,
  destLon: number
): Promise<CustomRouteResponse> {
  const res = await fetch(`${API_BASE_URL}/api/road_damage/calculate_custom_route`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ startLat, startLon, destLat, destLon }),
  });
  if (!res.ok) throw new Error("Rota hesaplanamadı.");
  return res.json();
}

export interface SafeRouteResponse {
  routeCoords: [number, number][];
  distanceMeters: number;
  algorithm: "astar" | "dijkstra";
  riskScore: number;
  damagePointsConsidered: number;
  blockagesConsidered: number;
}

export async function getSafeRoute(
  startLat: number,
  startLon: number,
  destLat: number,
  destLon: number,
  radiusKm: number = 3.0
): Promise<SafeRouteResponse> {
  const res = await fetch(`${API_BASE_URL}/api/road_damage/safe_route`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ startLat, startLon, destLat, destLon, radiusKm }),
  });
  if (!res.ok) {
    const detail = await res.json().catch(() => null);
    throw new Error(detail?.detail || "Risk ağırlıklı rota hesaplanamadı.");
  }
  return res.json();
}

export interface HeatmapResponse {
  points: [number, number, number][];
  bounds: { west: number; south: number; east: number; north: number };
  generatedFrom: {
    totalReports: number;
    bySource: Record<string, number>;
    source: string;
  };
}

export async function getDamageHeatmap(
  latitude: number,
  longitude: number,
  radiusKm: number = 10.0
): Promise<HeatmapResponse> {
  const query = new URLSearchParams({
    latitude: String(latitude),
    longitude: String(longitude),
    radiusKm: String(radiusKm),
  });
  const res = await fetch(`${API_BASE_URL}/api/road_damage/heatmap?${query.toString()}`);
  if (!res.ok) throw new Error("Isı haritası verisi alınamadı.");
  return res.json();
}

export interface AuthUserResponse {
  status: string;
  message?: string;
  token?: string;
  user: {
    id: string;
    name: string;
    email: string;
    role: "survivor" | "responder" | "admin";
    city?: string;
    unit?: string;
  };
}

export async function registerUser(params: {
  name: string;
  email: string;
  password: string;
  role: "survivor" | "responder";
  city?: string;
  unit?: string;
}): Promise<AuthUserResponse> {
  const res = await fetch(`${API_BASE_URL}/api/auth/register`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify(params),
  });
  if (!res.ok) {
    const err = await res.json().catch(() => null);
    throw new Error(err?.detail || "Kayıt işlemi başarısız.");
  }
  return res.json();
}

export async function loginUser(params: {
  email: string;
  password: string;
  role?: "survivor" | "responder";
}): Promise<AuthUserResponse> {
  const res = await fetch(`${API_BASE_URL}/api/auth/login`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify(params),
  });
  if (!res.ok) {
    const err = await res.json().catch(() => null);
    throw new Error(err?.detail || "Giriş işlemi başarısız.");
  }
  return res.json();
}

export async function fetchCurrentUserProfile(token?: string): Promise<AuthUserResponse> {
  const res = await fetch(`${API_BASE_URL}/api/auth/me${token ? `?token=${encodeURIComponent(token)}` : ''}`);
  if (!res.ok) throw new Error("Kullanıcı profili alınamadı.");
  return res.json();
}

export interface ChatMessage {
  id: string;
  senderId: string;
  senderName: string;
  senderUnit?: string;
  text: string;
  timestamp: string;
}

export async function sendChatMessage(token: string, text: string): Promise<ChatMessage> {
  const res = await fetch(`${API_BASE_URL}/api/chat/send`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ token, text }),
  });
  if (!res.ok) {
    const err = await res.json().catch(() => null);
    throw new Error(err?.detail || "Mesaj gönderilemedi.");
  }
  const data = await res.json();
  return data.message;
}

export async function fetchChatMessages(token: string, limit: number = 50): Promise<ChatMessage[]> {
  const res = await fetch(`${API_BASE_URL}/api/chat/messages?token=${encodeURIComponent(token)}&limit=${limit}`);
  if (!res.ok) throw new Error("Sohbet mesajları alınamadı.");
  const data = await res.json();
  return data.messages || [];
}
