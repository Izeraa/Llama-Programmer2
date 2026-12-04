import { useMemo, useState } from 'react';
import {
  Check,
  Copy,
  FileCode2,
  FolderTree,
  Search,
  Terminal,
  Cpu,
  Network,
  Layers,
  ExternalLink,
} from 'lucide-react';

type TabKey = 'overview' | 'launcher' | 'catalog' | 'source';
type CatalogCategory = 'all' | 'code' | 'text' | 'image' | 'heavy';
type RunMode = 'termux_llama_server' | 'llamafile_sh';
type HardwareMode = 'disable' | 'auto';
type PerfMode = 'balanced' | 'eco' | 'high' | 'max';

interface ModelPreset {
  id: string;
  label: string;
  category: Exclude<CatalogCategory, 'all'>;
  sizeLabel: string;
  modelFileName: string;
  outputLlamafileName: string;
  url: string;
}

const MODEL_PRESETS: ModelPreset[] = [
  {
    id: 'qwen25-coder-0.5b',
    label: 'Qwen 2.5 Coder 0.5B',
    category: 'code',
    sizeLabel: '420 MB',
    modelFileName: 'qwen2.5-coder-0.5b-instruct-q5_k_m.gguf',
    outputLlamafileName: 'Qwen-Coder-0.5B.llamafile',
    url: 'https://huggingface.co/Qwen/Qwen2.5-Coder-0.5B-Instruct-GGUF/resolve/main/qwen2.5-coder-0.5b-instruct-q5_k_m.gguf',
  },
  {
    id: 'qwen3-0.6b',
    label: 'Qwen 3 0.6B',
    category: 'text',
    sizeLabel: '400 MB',
    modelFileName: 'Qwen3-0.6B-Q4_K_M.gguf',
    outputLlamafileName: 'Qwen3-0.6B.llamafile',
    url: 'https://huggingface.co/unsloth/Qwen3-0.6B-GGUF/resolve/main/Qwen3-0.6B-Q4_K_M.gguf',
  },
  {
    id: 'qwen25-0.5b',
    label: 'Qwen 2.5 0.5B Instruct',
    category: 'text',
    sizeLabel: '400 MB',
    modelFileName: 'qwen2.5-0.5b-instruct-q4_k_m.gguf',
    outputLlamafileName: 'Qwen2.5-0.5B.llamafile',
    url: 'https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF/resolve/main/qwen2.5-0.5b-instruct-q4_k_m.gguf',
  },
  {
    id: 'llama32-1b',
    label: 'Llama 3.2 1B Instruct',
    category: 'text',
    sizeLabel: '770 MB',
    modelFileName: 'Llama-3.2-1B-Instruct-Q4_K_M.gguf',
    outputLlamafileName: 'Llama-3.2-1B.llamafile',
    url: 'https://huggingface.co/bartowski/Llama-3.2-1B-Instruct-GGUF/resolve/main/Llama-3.2-1B-Instruct-Q4_K_M.gguf',
  },
  {
    id: 'gemma3-1b',
    label: 'Gemma 3 1B Instruct',
    category: 'text',
    sizeLabel: '800 MB',
    modelFileName: 'gemma-3-1b-it-Q4_K_M.gguf',
    outputLlamafileName: 'Gemma-3-1B.llamafile',
    url: 'https://huggingface.co/bartowski/google_gemma-3-1b-it-GGUF/resolve/main/google_gemma-3-1b-it-Q4_K_M.gguf',
  },
  {
    id: 'qwen25-coder-1.5b',
    label: 'Qwen 2.5 Coder 1.5B Q4_K_M',
    category: 'code',
    sizeLabel: '1.0 GB',
    modelFileName: 'qwen2.5-coder-1.5b-instruct-q4_k_m.gguf',
    outputLlamafileName: 'Qwen2.5-Coder-1.5B.llamafile',
    url: 'https://huggingface.co/Qwen/Qwen2.5-Coder-1.5B-Instruct-GGUF/resolve/main/qwen2.5-coder-1.5b-instruct-q4_k_m.gguf',
  },
  {
    id: 'qwen25-1.5b',
    label: 'Qwen 2.5 1.5B Instruct',
    category: 'text',
    sizeLabel: '1.0 GB',
    modelFileName: 'qwen2.5-1.5b-instruct-q4_k_m.gguf',
    outputLlamafileName: 'Qwen2.5-1.5B.llamafile',
    url: 'https://huggingface.co/Qwen/Qwen2.5-1.5B-Instruct-GGUF/resolve/main/qwen2.5-1.5b-instruct-q4_k_m.gguf',
  },
  {
    id: 'smollm2-1.7b',
    label: 'SmolLM2 1.7B Instruct',
    category: 'text',
    sizeLabel: '1.0 GB',
    modelFileName: 'smollm2-1.7b-instruct-q4_k_m.gguf',
    outputLlamafileName: 'SmolLM2-1.7B.llamafile',
    url: 'https://huggingface.co/HuggingFaceTB/SmolLM2-1.7B-Instruct-GGUF/resolve/main/smollm2-1.7b-instruct-q4_k_m.gguf',
  },
  {
    id: 'qwen3-1.7b',
    label: 'Qwen 3 1.7B',
    category: 'text',
    sizeLabel: '1.2 GB',
    modelFileName: 'Qwen_Qwen3-1.7B-Q4_K_M.gguf',
    outputLlamafileName: 'Qwen3-1.7B.llamafile',
    url: 'https://huggingface.co/bartowski/Qwen_Qwen3-1.7B-GGUF/resolve/main/Qwen_Qwen3-1.7B-Q4_K_M.gguf',
  },
  {
    id: 'qwen25-3b',
    label: 'Qwen 2.5 3B Instruct',
    category: 'text',
    sizeLabel: '1.9 GB',
    modelFileName: 'qwen2.5-3b-instruct-q4_k_m.gguf',
    outputLlamafileName: 'Qwen2.5-3B.llamafile',
    url: 'https://huggingface.co/Qwen/Qwen2.5-3B-Instruct-GGUF/resolve/main/qwen2.5-3b-instruct-q4_k_m.gguf',
  },
  {
    id: 'llama32-3b',
    label: 'Llama 3.2 3B Instruct',
    category: 'text',
    sizeLabel: '2.0 GB',
    modelFileName: 'Llama-3.2-3B-Instruct-Q4_K_M.gguf',
    outputLlamafileName: 'Llama-3.2-3B.llamafile',
    url: 'https://huggingface.co/bartowski/Llama-3.2-3B-Instruct-GGUF/resolve/main/Llama-3.2-3B-Instruct-Q4_K_M.gguf',
  },
  {
    id: 'qwen25-coder-3b-q4',
    label: 'Qwen 2.5 Coder 3B Q4_K_M',
    category: 'code',
    sizeLabel: '2.0 GB',
    modelFileName: 'qwen2.5-coder-3b-instruct-q4_k_m.gguf',
    outputLlamafileName: 'Qwen2.5-Coder-3B-Q4_K_M.llamafile',
    url: 'https://huggingface.co/Qwen/Qwen2.5-Coder-3B-Instruct-GGUF/resolve/main/qwen2.5-coder-3b-instruct-q4_k_m.gguf',
  },
  {
    id: 'sd-turbo-q4',
    label: 'SD-Turbo Imagem q4_0',
    category: 'image',
    sizeLabel: '1.8 GB',
    modelFileName: 'sd-turbo-q4_0.llamafile',
    outputLlamafileName: 'SD-Turbo-q4_0.llamafile',
    url: 'https://huggingface.co/Mozilla/sd-turbo-llamafile/resolve/main/sd-turbo-q4_0.llamafile?download=true',
  },
  {
    id: 'sd-turbo-q8',
    label: 'SD-Turbo Imagem q8_0',
    category: 'image',
    sizeLabel: '2.1 GB',
    modelFileName: 'sd-turbo-q8_0.llamafile',
    outputLlamafileName: 'SD-Turbo-q8_0.llamafile',
    url: 'https://huggingface.co/Mozilla/sd-turbo-llamafile/resolve/main/sd-turbo-q8_0.llamafile?download=true',
  },
  {
    id: 'qwen25-coder-3b-f16',
    label: 'Qwen 2.5 Coder 3B f16',
    category: 'heavy',
    sizeLabel: '6.2 GB',
    modelFileName: 'Qwen2.5-Coder-3B-Instruct-f16.gguf',
    outputLlamafileName: 'Qwen2.5-Coder-3B-f16.llamafile',
    url: 'https://huggingface.co/bartowski/Qwen2.5-Coder-3B-Instruct-GGUF/resolve/main/Qwen2.5-Coder-3B-Instruct-f16.gguf',
  },
  {
    id: 'deepseek-coder-6.7b',
    label: 'DeepSeek Coder 6.7B Q3_K_L',
    category: 'heavy',
    sizeLabel: '3.3 GB',
    modelFileName: 'deepseek-coder-6.7b-instruct-Q3_K_L.gguf',
    outputLlamafileName: 'Deepseek-Coder-6.7B-Q3_K_L.llamafile',
    url: 'https://huggingface.co/second-state/Deepseek-Coder-6.7B-Instruct-GGUF/resolve/main/deepseek-coder-6.7b-instruct-Q3_K_L.gguf',
  },
  {
    id: 'qwen25-coder-7b-q4',
    label: 'Qwen 2.5 Coder 7B Q4_K_M (1/2)',
    category: 'heavy',
    sizeLabel: '3.7 GB',
    modelFileName: 'qwen2.5-coder-7b-instruct-q4_k_m-00001-of-00002.gguf',
    outputLlamafileName: 'Qwen2.5-Coder-7B-Q4_K_M.llamafile',
    url: 'https://huggingface.co/Qwen/Qwen2.5-Coder-7B-Instruct-GGUF/resolve/main/qwen2.5-coder-7b-instruct-q4_k_m-00001-of-00002.gguf',
  },
  {
    id: 'qwen25-coder-7b-f16',
    label: 'Qwen 2.5 Coder 7B f16',
    category: 'heavy',
    sizeLabel: '15.2 GB',
    modelFileName: 'Qwen2.5-Coder-7B-Instruct-f16.gguf',
    outputLlamafileName: 'Qwen2.5-Coder-7B-f16.llamafile',
    url: 'https://huggingface.co/bartowski/Qwen2.5-Coder-7B-Instruct-GGUF/resolve/main/Qwen2.5-Coder-7B-Instruct-f16.gguf',
  },
];

const PERF_CONFIG: Record<PerfMode, { label: string; contextSize: number; threadsHint: string }> = {
  balanced: { label: 'Equilibrado (metade threads · ctx 2048)', contextSize: 2048, threadsHint: '4' },
  eco: { label: 'Econômico (1 thread · ctx 1024)', contextSize: 1024, threadsHint: '1' },
  high: { label: 'Alto Desempenho (todas threads · ctx 4096)', contextSize: 4096, threadsHint: '8' },
  max: { label: 'Máximo (todas threads · ctx 8192)', contextSize: 8192, threadsHint: '8' },
};

const SPLIT_MATRIX = [
  {
    capability: '1. Iniciar .llamafile baixados e expor na rede',
    waylandDroid: 'Misturado em BridgeActivity com apps GitHub',
    wineDroid: 'Removido (foco desktop/apps)',
    llamaProgrammer: 'Tela principal dedicada · seletor .brains + OpenDocument + LAN 0.0.0.0',
  },
  {
    capability: '2. Baixar modelos e empacotar',
    waylandDroid: 'Download HTTP Range + zipalign + .args',
    wineDroid: 'Removido',
    llamaProgrammer: '18 presets + URL personalizada + StatFs + llamafile 0.10.6 + zipalign',
  },
  {
    capability: 'Velocidade de inferência (Sem PRoot)',
    waylandDroid: 'Alternava entre Termux nativo e PRoot lento',
    wineDroid: 'Mantém PRoot para apps gráficos Linux',
    llamaProgrammer: '100% nativo ARM64 (Termux llama-server ou sh .llamafile sem ptrace)',
  },
  {
    capability: 'Serviço 2º Plano, WakeLock e Encaminhador LAN',
    waylandDroid: 'BridgeSessionService',
    wineDroid: 'Sessão Wayland/Wine',
    llamaProgrammer: 'LlamaProgrammerService (ServerSocket 0.0.0.0 -> 127.0.0.1 + WifiLock)',
  },
  {
    capability: 'Detecção automática de IP e Porta',
    waylandDroid: 'Acoplado ao UbuntuContainerManager',
    wineDroid: 'Não utilizado',
    llamaProgrammer: 'EndpointDetector nativo (/proc/net/tcp + NetworkInterface + /health)',
  },
  {
    capability: 'Compositor Wayland C/NDK + Mouse Azul',
    waylandDroid: 'CompositorActivity + main_compositor.c',
    wineDroid: 'Permanece no WineDroid',
    llamaProgrammer: 'Excluído (APK leve focado em servidor LLM e Grifo Agent)',
  },
];

// Load real Android source files from disk at build time
const rawAndroidModules = import.meta.glob(
  [
    '/app/**/*.kt',
    '/app/**/*.xml',
    '/app/**/*.kts',
    '/common-core/**/*.kt',
    '/common-core/**/*.kts',
    '/common-core/**/*.md',
    '/build.gradle.kts',
    '/settings.gradle.kts',
    '/gradle.properties',
    '/11ai_studio_code.sh',
    '/README_PTBR.md',
    '/.github/workflows/*.yml',
  ],
  { query: '?raw', import: 'default', eager: true }
) as Record<string, string>;

const MASCOT_IMAGE_URL = '/assets/aistudio/file_000000005240820ebec8afda9c11607a_1cdfa8bc.png';

export default function App() {
  const [activeTab, setActiveTab] = useState<TabKey>('overview');
  const [mascotError, setMascotError] = useState<boolean>(false);

  // Launcher generator state
  const [selectedPresetId, setSelectedPresetId] = useState<string>(MODEL_PRESETS[0].id);
  const [runMode, setRunMode] = useState<RunMode>('termux_llama_server');
  const [hardwareMode, setHardwareMode] = useState<HardwareMode>('disable');
  const [perfMode, setPerfMode] = useState<PerfMode>('balanced');
  const [threads, setThreads] = useState<number>(2);
  const [ctxSize, setCtxSize] = useState<number>(1024);
  const [useMlock, setUseMlock] = useState<boolean>(false);
  const [useNoMmap, setUseNoMmap] = useState<boolean>(false);
  const [port, setPort] = useState<number>(8080);
  const [exposeLan, setExposeLan] = useState<boolean>(false);
  const [copiedId, setCopiedId] = useState<string | null>(null);

  // Catalog filter state
  const [catalogCategory, setCatalogCategory] = useState<CatalogCategory>('all');
  const [catalogSearch, setCatalogSearch] = useState<string>('');

  // Android file browser state
  const sourceEntries = useMemo(() => {
    return Object.entries(rawAndroidModules)
      .map(([path, content]) => ({
        path: path.startsWith('/') ? path.slice(1) : path,
        content,
        lines: content.split('\n').length,
      }))
      .sort((a, b) => a.path.localeCompare(b.path));
  }, []);

  const [selectedFilePath, setSelectedFilePath] = useState<string>(
    'app/src/main/java/org/wayland/llamaprogrammer/LlamaProgrammerActivity.kt'
  );
  const [fileFilter, setFileFilter] = useState<string>('');

  const selectedPreset = useMemo(
    () => MODEL_PRESETS.find((p) => p.id === selectedPresetId) ?? MODEL_PRESETS[0],
    [selectedPresetId]
  );

  const handlePerfChange = (nextPerf: PerfMode) => {
    setPerfMode(nextPerf);
    const cfg = PERF_CONFIG[nextPerf];
    setCtxSize(cfg.contextSize);
    setThreads(Math.min(20, Math.max(1, Number(cfg.threadsHint) || 2)));
  };

  const generatedArtifacts = useMemo(() => {
    const safePort = Number.isFinite(port) ? Math.min(65535, Math.max(1024, port)) : 8080;
    const safeThreads = Number.isFinite(threads) ? Math.min(20, Math.max(1, Math.round(threads))) : 2;
    const safeCtxSize = Number.isFinite(ctxSize) ? Math.min(32768, Math.max(256, Math.round(ctxSize))) : 1024;
    const bindHost = exposeLan ? '0.0.0.0' : '127.0.0.1';
    const ngl = hardwareMode === 'auto' ? 20 : 0;

    const cliFlags = [
      `--threads ${safeThreads}`,
      `--ctx-size ${safeCtxSize}`,
      useMlock ? '--mlock' : null,
      useNoMmap ? '--no-mmap' : null,
    ]
      .filter(Boolean)
      .join(' ');

    const argsText = [
      '-m',
      `/zip/${selectedPreset.modelFileName}`,
      '--ctx-size',
      String(safeCtxSize),
      '-n',
      '512',
      '--threads',
      String(safeThreads),
      '--gpu',
      hardwareMode,
      '-ngl',
      String(ngl),
      ...(useMlock ? ['--mlock'] : []),
      ...(useNoMmap ? ['--no-mmap'] : ['--load-mode', 'mmap']),
      '...',
    ].join('\n');

    let commandScript = '';
    if (runMode === 'termux_llama_server') {
      commandScript = [
        `mkdir -p ~/.termux && (grep -q 'allow-external-apps=true' ~/.termux/termux.properties 2>/dev/null || echo 'allow-external-apps=true' >> ~/.termux/termux.properties)`,
        `command -v llama-server >/dev/null 2>&1 || (pkg update -y && pkg install -y llama-cpp curl)`,
        `BRAINS_DIR="$HOME/LlamaProgrammer/.brains"; mkdir -p "$BRAINS_DIR/models" && cd "$BRAINS_DIR"`,
        `M=$(ls -S "$BRAINS_DIR/models/${selectedPreset.modelFileName}" "/sdcard/LlamaProgrammer/.brains/models/${selectedPreset.modelFileName}" "/sdcard/WaylandDroid/.brains/models/${selectedPreset.modelFileName}" 2>/dev/null | head -n1)`,
        `[ ! -s "$M" ] && curl -fL --retry 3 -C - -o "$BRAINS_DIR/models/${selectedPreset.modelFileName}.part" '${selectedPreset.url}' && mv "$BRAINS_DIR/models/${selectedPreset.modelFileName}.part" "$BRAINS_DIR/models/${selectedPreset.modelFileName}" && M="$BRAINS_DIR/models/${selectedPreset.modelFileName}"`,
        `llama-server -m "$M" --host ${bindHost} --port ${safePort} ${cliFlags} -ngl ${ngl}`,
      ].join('\n');
    } else {
      commandScript = [
        `BRAINS_DIR="$HOME/LlamaProgrammer/.brains"; mkdir -p "$BRAINS_DIR/models" && cd "$BRAINS_DIR"`,
        `sh "$BRAINS_DIR/${selectedPreset.outputLlamafileName}" --server --nobrowser --host ${bindHost} --port ${safePort} ${cliFlags} || \\`,
        `  llama-server -m "$BRAINS_DIR/models/${selectedPreset.modelFileName}" --host ${bindHost} --port ${safePort} ${cliFlags} -ngl ${ngl}`,
      ].join('\n');
    }

    const directLines = [
      runMode === 'llamafile_sh'
        ? `llamafile -m ${selectedPreset.modelFileName} \\`
        : `llama-server -m ${selectedPreset.modelFileName} \\`,
      ...(runMode === 'llamafile_sh' ? ['  --server \\'] : []),
      `  --host ${bindHost} \\`,
      `  --port ${safePort} \\`,
      `  --threads ${safeThreads} \\`,
      `  --ctx-size ${safeCtxSize}`,
    ];
    if (useMlock) {
      directLines[directLines.length - 1] += ' \\';
      directLines.push('  --mlock');
    }
    if (useNoMmap) {
      directLines[directLines.length - 1] += ' \\';
      directLines.push('  --no-mmap');
    }
    const directCliSnippet = directLines.join('\n');

    const grifoSnippet = exposeLan
      ? `http://<IP_DO_CELULAR>:${safePort}/v1`
      : `adb forward tcp:${safePort} tcp:${safePort} && export OPENAI_BASE_URL=http://127.0.0.1:${safePort}/v1`;

    return {
      safePort,
      safeThreads,
      safeCtxSize,
      bindHost,
      argsText,
      commandScript,
      directCliSnippet,
      grifoSnippet,
    };
  }, [selectedPreset, runMode, hardwareMode, threads, ctxSize, useMlock, useNoMmap, port, exposeLan]);

  const filteredCatalog = useMemo(() => {
    const q = catalogSearch.trim().toLowerCase();
    return MODEL_PRESETS.filter((item) => {
      if (catalogCategory !== 'all' && item.category !== catalogCategory) return false;
      if (!q) return true;
      return (
        item.label.toLowerCase().includes(q) ||
        item.modelFileName.toLowerCase().includes(q) ||
        item.outputLlamafileName.toLowerCase().includes(q)
      );
    });
  }, [catalogCategory, catalogSearch]);

  const filteredSourceFiles = useMemo(() => {
    const q = fileFilter.trim().toLowerCase();
    if (!q) return sourceEntries;
    return sourceEntries.filter((f) => f.path.toLowerCase().includes(q));
  }, [sourceEntries, fileFilter]);

  const activeSourceFile = useMemo(() => {
    return (
      sourceEntries.find((f) => f.path === selectedFilePath) ??
      sourceEntries[0] ?? { path: '', content: '', lines: 0 }
    );
  }, [sourceEntries, selectedFilePath]);

  const copyText = (id: string, text: string) => {
    navigator.clipboard.writeText(text).then(() => {
      setCopiedId(id);
      window.setTimeout(() => setCopiedId((prev) => (prev === id ? null : prev)), 1800);
    });
  };

  return (
    <div className="min-h-screen bg-slate-950 text-slate-100 flex flex-col">
      {/* 3-Zone Top Bar */}
      <header className="border-b border-slate-800 bg-slate-950">
        <div className="max-w-7xl mx-auto px-6 h-16 flex items-center justify-between gap-8">
          <a
            href="#overview"
            onClick={(e) => {
              e.preventDefault();
              setActiveTab('overview');
            }}
            className="text-lg font-bold tracking-tight text-slate-50 whitespace-nowrap shrink-0"
          >
            Llama Programmer
          </a>

          <nav className="hidden md:flex items-center gap-6 text-sm font-medium text-slate-400">
            <button
              type="button"
              onClick={() => setActiveTab('overview')}
              className={`whitespace-nowrap shrink-0 py-1 transition-colors border-b-2 ${
                activeTab === 'overview'
                  ? 'text-slate-50 border-emerald-500'
                  : 'border-transparent hover:text-slate-200'
              }`}
            >
              Arquitetura
            </button>
            <button
              type="button"
              onClick={() => setActiveTab('launcher')}
              className={`whitespace-nowrap shrink-0 py-1 transition-colors border-b-2 ${
                activeTab === 'launcher'
                  ? 'text-slate-50 border-emerald-500'
                  : 'border-transparent hover:text-slate-200'
              }`}
            >
              Comandos
            </button>
            <button
              type="button"
              onClick={() => setActiveTab('catalog')}
              className={`whitespace-nowrap shrink-0 py-1 transition-colors border-b-2 ${
                activeTab === 'catalog'
                  ? 'text-slate-50 border-emerald-500'
                  : 'border-transparent hover:text-slate-200'
              }`}
            >
              Modelos
            </button>
            <button
              type="button"
              onClick={() => setActiveTab('source')}
              className={`whitespace-nowrap shrink-0 py-1 transition-colors border-b-2 ${
                activeTab === 'source'
                  ? 'text-slate-50 border-emerald-500'
                  : 'border-transparent hover:text-slate-200'
              }`}
            >
              Código Android
            </button>
          </nav>

          <div className="flex items-center gap-3 shrink-0">
            <button
              type="button"
              onClick={() => copyText('header-cmd', generatedArtifacts.commandScript)}
              className="px-4 py-2 text-xs font-semibold text-slate-950 bg-emerald-400 hover:bg-emerald-300 rounded-lg transition-colors whitespace-nowrap shrink-0 flex items-center gap-2"
            >
              {copiedId === 'header-cmd' ? <Check className="w-3.5 h-3.5" /> : <Copy className="w-3.5 h-3.5" />}
              {copiedId === 'header-cmd' ? 'Script Copiado' : 'Copiar Script'}
            </button>
          </div>
        </div>

        {/* Mobile Nav Row */}
        <div className="md:hidden border-t border-slate-800 px-4 py-2 flex items-center gap-2 overflow-x-auto">
          {([
            ['overview', 'Arquitetura'],
            ['launcher', 'Comandos'],
            ['catalog', 'Modelos'],
            ['source', 'Código Android'],
          ] as [TabKey, string][]).map(([key, label]) => (
            <button
              key={key}
              type="button"
              onClick={() => setActiveTab(key)}
              className={`px-3 py-1.5 text-xs font-medium rounded-md whitespace-nowrap shrink-0 ${
                activeTab === key ? 'bg-slate-800 text-slate-50' : 'text-slate-400 hover:text-slate-200'
              }`}
            >
              {label}
            </button>
          ))}
        </div>
      </header>

      <main className="flex-1 max-w-7xl w-full mx-auto px-6 py-8">
        {activeTab === 'overview' && (
          <div className="space-y-8">
            {/* Hero Summary */}
            <section className="grid grid-cols-1 lg:grid-cols-12 gap-6 items-stretch">
              <div className="lg:col-span-8 bg-slate-900/60 border border-slate-800 rounded-xl p-6 flex flex-col justify-between">
                <div>
                  <div className="text-xs text-slate-400 mb-3">
                    <span>Split do WaylandDroid</span>
                    <span className="mx-2" aria-hidden="true">·</span>
                    <span>Execução Nativa ARM64 (Sem PRoot)</span>
                    <span className="mx-2" aria-hidden="true">·</span>
                    <span>Android SDK 35</span>
                  </div>
                  <h1 className="text-3xl font-bold tracking-tight text-slate-50 text-balance mb-3">
                    Llama Programmer focado em velocidade nativa e rede local
                  </h1>
                  <p className="text-sm text-slate-300 leading-relaxed max-w-2xl">
                    O app foi enxugado para suas duas funções centrais: <strong className="text-slate-100">1) iniciar os modelos <span className="font-mono">.llamafile</span> / <span className="font-mono">.gguf</span> baixados e expor na rede (LAN)</strong>, e <strong className="text-slate-100">2) baixar e empacotar novos modelos</strong>. Removemos a camada PRoot (que intercepta syscalls via <span className="font-mono">ptrace</span> e derruba a velocidade de inferência) para rodar direto no binário nativo ARM64 (<span className="font-mono">llama-server</span> no Termux ou <span className="font-mono">sh .llamafile</span>) com máximo de tokens/s para o <strong className="text-slate-100">Grifo Agent</strong>.
                  </p>
                  <p className="text-xs text-slate-400 mt-4 leading-relaxed">
                    Compatibilidade ativa: modelos já baixados em{' '}
                    <span className="font-mono text-slate-300">WaylandDroid/.brains</span> continuam aparecendo na lista para execução imediata.
                  </p>
                </div>

                <div className="mt-6 pt-5 border-t border-slate-800 flex flex-wrap items-center gap-4 text-xs text-slate-400">
                  <button
                    type="button"
                    onClick={() => setActiveTab('source')}
                    className="px-4 py-2 bg-slate-100 text-slate-950 font-semibold rounded-lg hover:bg-white transition-colors whitespace-nowrap shrink-0"
                  >
                    Inspecionar Arquivos Android
                  </button>
                  <button
                    type="button"
                    onClick={() => setActiveTab('launcher')}
                    className="px-4 py-2 border border-slate-700 text-slate-200 font-medium rounded-lg hover:bg-slate-800 transition-colors whitespace-nowrap shrink-0"
                  >
                    Gerar Comando Nativo
                  </button>
                  <a
                    href="https://github.com/Izeraa/Llama-Programmer"
                    target="_blank"
                    rel="noreferrer"
                    className="inline-flex items-center gap-1.5 text-slate-300 hover:text-white transition-colors whitespace-nowrap shrink-0"
                  >
                    GitHub Llama-Programmer <ExternalLink className="w-3.5 h-3.5" />
                  </a>
                </div>
              </div>

              <div className="lg:col-span-4 bg-slate-900/60 border border-slate-800 rounded-xl overflow-hidden flex flex-col">
                <div className="flex-1 bg-[#1E1844] flex items-center justify-center min-h-[260px]">
                  {mascotError ? (
                    <div className="w-full h-full min-h-[260px] bg-gradient-to-br from-slate-900 via-slate-900 to-emerald-950/50 flex flex-col items-center justify-center p-6 text-center">
                      <Terminal className="w-10 h-10 text-emerald-400 mb-3" />
                      <p className="text-sm font-semibold text-slate-100">Llama Programmer</p>
                      <p className="text-xs text-slate-400 mt-1">Mascote e ícone oficial do APK Android</p>
                    </div>
                  ) : (
                    <img
                      src={MASCOT_IMAGE_URL}
                      alt="Mascote do Llama Programmer programando com óculos, fone Linux e caneca LLM Power ao lado de placa Llamafile"
                      referrerPolicy="no-referrer"
                      onError={() => setMascotError(true)}
                      className="w-full h-full aspect-square object-contain block"
                    />
                  )}
                </div>
                <div className="border-t border-slate-800 bg-slate-900/80 px-5 py-3">
                  <p className="text-xs font-medium text-slate-100">
                    Ícone oficial do APK &amp; cabeçalho nativo
                  </p>
                  <p className="text-[11px] text-slate-400 mt-0.5 font-mono">
                    ic_launcher · ic_launcher_round · ic_app_logo
                  </p>
                </div>
              </div>
            </section>

            {/* Architecture Spec Strip */}
            <section className="bg-slate-900/40 border border-slate-800 rounded-xl grid grid-cols-2 lg:grid-cols-5 divide-y lg:divide-y-0 lg:divide-x divide-slate-800">
              <div className="p-4">
                <p className="text-xs text-slate-400">Módulos Gradle</p>
                <p className="text-sm font-mono font-semibold text-slate-100 mt-1 tabular-nums">:app · :common-core</p>
              </div>
              <div className="p-4">
                <p className="text-xs text-slate-400">Catálogo</p>
                <p className="text-sm font-mono font-semibold text-slate-100 mt-1 tabular-nums">
                  {MODEL_PRESETS.length} presets + URL
                </p>
              </div>
              <div className="p-4">
                <p className="text-xs text-slate-400">Arquivos Android</p>
                <p className="text-sm font-mono font-semibold text-slate-100 mt-1 tabular-nums">
                  {sourceEntries.length} arquivos
                </p>
              </div>
              <div className="p-4">
                <p className="text-xs text-slate-400">Pasta no Aparelho</p>
                <p className="text-sm font-mono font-semibold text-slate-100 mt-1">/LlamaProgrammer/.brains</p>
              </div>
              <div className="p-4 col-span-2 lg:col-span-1">
                <p className="text-xs text-slate-400">Execução Padrão</p>
                <p className="text-sm font-mono font-semibold text-emerald-400 mt-1">ARM64 Nativo (Sem PRoot)</p>
              </div>
            </section>

            {/* 4 Pillars */}
            <section className="grid grid-cols-1 md:grid-cols-2 lg:grid-cols-4 gap-4">
              <div className="bg-slate-900/40 border border-slate-800 rounded-xl p-5">
                <Terminal className="w-5 h-5 text-emerald-400 mb-3" />
                <h3 className="text-sm font-semibold text-slate-100 mb-1.5">1. Iniciar .llamafile Baixados</h3>
                <p className="text-xs text-slate-400 leading-relaxed">
                  Execução direta em 2º plano ou via Termux nativo (llama-server ARM64) sem ptrace do PRoot.
                </p>
              </div>
              <div className="bg-slate-900/40 border border-slate-800 rounded-xl p-5">
                <Layers className="w-5 h-5 text-emerald-400 mb-3" />
                <h3 className="text-sm font-semibold text-slate-100 mb-1.5">2. Baixar + Empacotar</h3>
                <p className="text-xs text-slate-400 leading-relaxed">
                  Retomada HTTP Range, checagem StatFs e empacotamento automático com llamafile-0.10.6 + zipalign + .args.
                </p>
              </div>
              <div className="bg-slate-900/40 border border-slate-800 rounded-xl p-5">
                <Network className="w-5 h-5 text-emerald-400 mb-3" />
                <h3 className="text-sm font-semibold text-slate-100 mb-1.5">Exposição LAN + WakeLock</h3>
                <p className="text-xs text-slate-400 leading-relaxed">
                  LlamaProgrammerService mantém CPU/Wi-Fi ativos e encaminha 0.0.0.0:porta para 127.0.0.1:porta.
                </p>
              </div>
              <div className="bg-slate-900/40 border border-slate-800 rounded-xl p-5">
                <Cpu className="w-5 h-5 text-emerald-400 mb-3" />
                <h3 className="text-sm font-semibold text-slate-100 mb-1.5">Grifo Agent (Rust PC)</h3>
                <p className="text-xs text-slate-400 leading-relaxed">
                  EndpointDetector lê /proc/net/tcp e /health para conectar o Grifo Agent via LAN ou adb forward.
                </p>
              </div>
            </section>

            {/* Split Matrix Table */}
            <section className="bg-slate-900/40 border border-slate-800 rounded-xl overflow-hidden">
              <div className="px-6 py-4 border-b border-slate-800 flex items-center justify-between gap-4">
                <div>
                  <h2 className="text-base font-semibold text-slate-100">
                    Matriz da Divisão: WaylandDroid → WineDroid + Llama Programmer
                  </h2>
                  <p className="text-xs text-slate-400 mt-0.5">
                    Comparativo dos componentes separados para máxima velocidade no Llama Programmer.
                  </p>
                </div>
              </div>
              <div className="overflow-x-auto">
                <table className="w-full text-left border-collapse text-xs">
                  <thead>
                    <tr className="border-b border-slate-800 bg-slate-900/70 text-slate-400">
                      <th className="py-3 px-6 font-medium">Funcionalidade</th>
                      <th className="py-3 px-4 font-medium">Original (WaylandDroid)</th>
                      <th className="py-3 px-4 font-medium">WineDroid</th>
                      <th className="py-3 px-6 font-medium text-emerald-400">Llama Programmer</th>
                    </tr>
                  </thead>
                  <tbody className="divide-y divide-slate-800/70">
                    {SPLIT_MATRIX.map((row) => (
                      <tr key={row.capability} className="hover:bg-slate-900/50 transition-colors">
                        <td className="py-3 px-6 font-medium text-slate-200">{row.capability}</td>
                        <td className="py-3 px-4 text-slate-400 font-mono">{row.waylandDroid}</td>
                        <td className="py-3 px-4 text-slate-400">{row.wineDroid}</td>
                        <td className="py-3 px-6 text-slate-100">{row.llamaProgrammer}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            </section>
          </div>
        )}

        {activeTab === 'launcher' && (
          <div className="grid grid-cols-1 lg:grid-cols-12 gap-6">
            {/* Configuration Panel */}
            <section className="lg:col-span-5 bg-slate-900/50 border border-slate-800 rounded-xl p-6 space-y-5">
              <div>
                <h2 className="text-base font-semibold text-slate-100">Parâmetros de Execução Nativa</h2>
                <p className="text-xs text-slate-400 mt-1">
                  Espelha os seletores de <span className="font-mono">LlamaProgrammerActivity.kt</span> sem camada PRoot.
                </p>
              </div>

              <div className="space-y-4">
                <div>
                  <label className="block text-xs font-medium text-slate-300 mb-1.5" htmlFor="preset-select">
                    Modelo (ModelCatalog.qwenPresets)
                  </label>
                  <select
                    id="preset-select"
                    value={selectedPresetId}
                    onChange={(e) => setSelectedPresetId(e.target.value)}
                    className="w-full bg-slate-950 border border-slate-700 rounded-lg px-3 py-2 text-xs text-slate-100 focus:outline-none focus:border-emerald-500"
                  >
                    {MODEL_PRESETS.map((p) => (
                      <option key={p.id} value={p.id}>
                        {p.label} ({p.sizeLabel})
                      </option>
                    ))}
                  </select>
                </div>

                <div>
                  <label className="block text-xs font-medium text-slate-300 mb-1.5" htmlFor="runmode-select">
                    Modo de Execução (Sem PRoot)
                  </label>
                  <select
                    id="runmode-select"
                    value={runMode}
                    onChange={(e) => setRunMode(e.target.value as RunMode)}
                    className="w-full bg-slate-950 border border-slate-700 rounded-lg px-3 py-2 text-xs text-slate-100 focus:outline-none focus:border-emerald-500"
                  >
                    <option value="termux_llama_server">Termux Nativo (llama-server ARM64 · Sem PHDR/PRoot)</option>
                    <option value="llamafile_sh">.llamafile Direto (sh ./nome.llamafile --server)</option>
                  </select>
                </div>

                <div className="grid grid-cols-2 gap-3">
                  <div>
                    <label className="block text-xs font-medium text-slate-300 mb-1.5" htmlFor="hw-select">
                      Hardware
                    </label>
                    <select
                      id="hw-select"
                      value={hardwareMode}
                      onChange={(e) => setHardwareMode(e.target.value as HardwareMode)}
                      className="w-full bg-slate-950 border border-slate-700 rounded-lg px-3 py-2 text-xs text-slate-100 focus:outline-none focus:border-emerald-500"
                    >
                      <option value="disable">Somente CPU (-ngl 0)</option>
                      <option value="auto">GPU Auto (-ngl 20)</option>
                    </select>
                  </div>

                  <div>
                    <label className="block text-xs font-medium text-slate-300 mb-1.5" htmlFor="perf-select">
                      Perfil Base
                    </label>
                    <select
                      id="perf-select"
                      value={perfMode}
                      onChange={(e) => handlePerfChange(e.target.value as PerfMode)}
                      className="w-full bg-slate-950 border border-slate-700 rounded-lg px-3 py-2 text-xs text-slate-100 focus:outline-none focus:border-emerald-500"
                    >
                      <option value="balanced">Equilibrado (ctx 2048)</option>
                      <option value="eco">Econômico (ctx 1024)</option>
                      <option value="high">Alto (ctx 4096)</option>
                      <option value="max">Máximo (ctx 8192)</option>
                    </select>
                  </div>
                </div>

                <div className="grid grid-cols-2 gap-3">
                  <div>
                    <label className="block text-xs font-medium text-slate-300 mb-1.5" htmlFor="threads-select">
                      Threads (--threads 1..20)
                    </label>
                    <select
                      id="threads-select"
                      value={threads}
                      onChange={(e) => setThreads(Number(e.target.value) || 2)}
                      className="w-full bg-slate-950 border border-slate-700 rounded-lg px-3 py-2 text-xs font-mono text-slate-100 focus:outline-none focus:border-emerald-500"
                    >
                      {Array.from({ length: 20 }, (_, i) => i + 1).map((n) => (
                        <option key={n} value={n}>
                          --threads {n}
                        </option>
                      ))}
                    </select>
                  </div>

                  <div>
                    <label className="block text-xs font-medium text-slate-300 mb-1.5" htmlFor="ctx-input">
                      Contexto (--ctx-size)
                    </label>
                    <input
                      id="ctx-input"
                      type="number"
                      min={256}
                      max={32768}
                      step={256}
                      value={ctxSize}
                      onChange={(e) => setCtxSize(Number(e.target.value) || 1024)}
                      className="w-full bg-slate-950 border border-slate-700 rounded-lg px-3 py-2 text-xs font-mono text-slate-100 focus:outline-none focus:border-emerald-500"
                    />
                  </div>
                </div>

                <div className="space-y-2">
                  <label className="flex items-start gap-2.5 px-3 py-2 rounded-lg border border-slate-700 bg-slate-950 text-xs text-slate-200 cursor-pointer">
                    <input
                      type="checkbox"
                      checked={useNoMmap}
                      onChange={(e) => setUseNoMmap(e.target.checked)}
                      className="accent-emerald-500 mt-0.5"
                    />
                    <span>
                      <span className="font-mono text-emerald-300">--no-mmap</span> · Impede mapeamento via FUSE no Android e força leitura direta estável
                    </span>
                  </label>

                  <label className="flex items-start gap-2.5 px-3 py-2 rounded-lg border border-slate-700 bg-slate-950 text-xs text-slate-200 cursor-pointer">
                    <input
                      type="checkbox"
                      checked={useMlock}
                      onChange={(e) => setUseMlock(e.target.checked)}
                      className="accent-emerald-500 mt-0.5"
                    />
                    <span>
                      <span className="font-mono text-emerald-300">--mlock</span> · Trava o modelo na RAM física para evitar swap e travamentos
                    </span>
                  </label>
                </div>

                <div className="grid grid-cols-2 gap-3 items-end">
                  <div>
                    <label className="block text-xs font-medium text-slate-300 mb-1.5" htmlFor="port-input">
                      Porta HTTP
                    </label>
                    <input
                      id="port-input"
                      type="number"
                      min={1024}
                      max={65535}
                      value={port}
                      onChange={(e) => setPort(Number(e.target.value) || 8080)}
                      className="w-full bg-slate-950 border border-slate-700 rounded-lg px-3 py-2 text-xs font-mono text-slate-100 focus:outline-none focus:border-emerald-500"
                    />
                  </div>
                  <label className="flex items-center gap-2.5 h-9 px-3 rounded-lg border border-slate-700 bg-slate-950 text-xs text-slate-200 cursor-pointer">
                    <input
                      type="checkbox"
                      checked={exposeLan}
                      onChange={(e) => setExposeLan(e.target.checked)}
                      className="accent-emerald-500"
                    />
                    Expor na LAN (0.0.0.0)
                  </label>
                </div>
              </div>

              <div className="pt-4 border-t border-slate-800 space-y-2 text-xs text-slate-400">
                <div className="flex justify-between">
                  <span>Bind efetivo</span>
                  <span className="font-mono text-slate-200 tabular-nums">
                    {generatedArtifacts.bindHost}:{generatedArtifacts.safePort}
                  </span>
                </div>
                <div className="flex justify-between">
                  <span>Threads / Contexto</span>
                  <span className="font-mono text-slate-200 tabular-nums">
                    {generatedArtifacts.safeThreads} threads · ctx {generatedArtifacts.safeCtxSize}
                  </span>
                </div>
                <div className="flex justify-between">
                  <span>Memória</span>
                  <span className="font-mono text-slate-200">
                    {useNoMmap ? '--no-mmap' : 'mmap'} · {useMlock ? '--mlock' : 'sem mlock'}
                  </span>
                </div>
                <div className="flex justify-between">
                  <span>Saída empacotada</span>
                  <span className="font-mono text-slate-200">{selectedPreset.outputLlamafileName}</span>
                </div>
                <div className="flex justify-between">
                  <span>Endpoints</span>
                  <span className="font-mono text-slate-200">/health · /v1/models · /v1/chat/completions</span>
                </div>
              </div>
            </section>

            {/* Generated Script & .args */}
            <section className="lg:col-span-7 space-y-6">
              <div className="bg-slate-900/50 border border-slate-800 rounded-xl overflow-hidden">
                <div className="px-5 py-3.5 border-b border-slate-800 flex items-center justify-between">
                  <span className="text-xs font-semibold text-slate-200">
                    Comando direto (Termux / CLI)
                  </span>
                  <button
                    type="button"
                    onClick={() => copyText('direct-cli', generatedArtifacts.directCliSnippet)}
                    className="px-3 py-1.5 text-xs font-medium bg-slate-800 hover:bg-slate-700 text-slate-100 rounded-md transition-colors flex items-center gap-1.5 whitespace-nowrap shrink-0"
                  >
                    {copiedId === 'direct-cli' ? <Check className="w-3.5 h-3.5 text-emerald-400" /> : <Copy className="w-3.5 h-3.5" />}
                    {copiedId === 'direct-cli' ? 'Copiado' : 'Copiar'}
                  </button>
                </div>
                <pre className="p-5 text-xs font-mono text-sky-300 overflow-x-auto leading-relaxed">
                  {generatedArtifacts.directCliSnippet}
                </pre>
              </div>

              <div className="bg-slate-900/50 border border-slate-800 rounded-xl overflow-hidden">
                <div className="px-5 py-3.5 border-b border-slate-800 flex items-center justify-between">
                  <span className="text-xs font-semibold text-slate-200">
                    Script completo (Termux RUN_COMMAND Nativo)
                  </span>
                  <button
                    type="button"
                    onClick={() => copyText('cmd-script', generatedArtifacts.commandScript)}
                    className="px-3 py-1.5 text-xs font-medium bg-slate-800 hover:bg-slate-700 text-slate-100 rounded-md transition-colors flex items-center gap-1.5 whitespace-nowrap shrink-0"
                  >
                    {copiedId === 'cmd-script' ? <Check className="w-3.5 h-3.5 text-emerald-400" /> : <Copy className="w-3.5 h-3.5" />}
                    {copiedId === 'cmd-script' ? 'Copiado' : 'Copiar'}
                  </button>
                </div>
                <pre className="p-5 text-xs font-mono text-emerald-300 overflow-x-auto leading-relaxed">
                  {generatedArtifacts.commandScript}
                </pre>
              </div>

              <div className="grid grid-cols-1 md:grid-cols-2 gap-6">
                <div className="bg-slate-900/50 border border-slate-800 rounded-xl overflow-hidden">
                  <div className="px-4 py-3 border-b border-slate-800 flex items-center justify-between">
                    <span className="text-xs font-semibold text-slate-200">Arquivo .args (zipalign)</span>
                    <button
                      type="button"
                      onClick={() => copyText('args-file', generatedArtifacts.argsText)}
                      className="text-xs text-slate-400 hover:text-slate-100 flex items-center gap-1"
                    >
                      {copiedId === 'args-file' ? <Check className="w-3.5 h-3.5 text-emerald-400" /> : <Copy className="w-3.5 h-3.5" />}
                      Copiar
                    </button>
                  </div>
                  <pre className="p-4 text-xs font-mono text-slate-300 overflow-x-auto leading-relaxed">
                    {generatedArtifacts.argsText}
                  </pre>
                </div>

                <div className="bg-slate-900/50 border border-slate-800 rounded-xl overflow-hidden">
                  <div className="px-4 py-3 border-b border-slate-800 flex items-center justify-between">
                    <span className="text-xs font-semibold text-slate-200">Conexão Grifo Agent (PC/Linux)</span>
                    <button
                      type="button"
                      onClick={() => copyText('grifo-cmd', generatedArtifacts.grifoSnippet)}
                      className="text-xs text-slate-400 hover:text-slate-100 flex items-center gap-1"
                    >
                      {copiedId === 'grifo-cmd' ? <Check className="w-3.5 h-3.5 text-emerald-400" /> : <Copy className="w-3.5 h-3.5" />}
                      Copiar
                    </button>
                  </div>
                  <div className="p-4 space-y-2">
                    <pre className="text-xs font-mono text-sky-300 overflow-x-auto whitespace-pre-wrap break-all">
                      {generatedArtifacts.grifoSnippet}
                    </pre>
                    <p className="text-xs text-slate-400 leading-relaxed">
                      O Grifo Agent em Rust roda no PC/Linux e consome o endpoint OpenAI-compatível servido pelo
                      celular em segundo plano.
                    </p>
                  </div>
                </div>
              </div>
            </section>
          </div>
        )}

        {activeTab === 'catalog' && (
          <div className="space-y-5">
            <div className="flex flex-col md:flex-row md:items-center justify-between gap-4">
              <div className="flex items-center gap-1 p-1 bg-slate-900 border border-slate-800 rounded-lg w-fit">
                {([
                  ['all', `Todos (${MODEL_PRESETS.length})`],
                  ['code', 'Código'],
                  ['text', 'Texto'],
                  ['image', 'Imagem'],
                  ['heavy', 'Pesados'],
                ] as [CatalogCategory, string][]).map(([key, label]) => (
                  <button
                    key={key}
                    type="button"
                    onClick={() => setCatalogCategory(key)}
                    className={`px-3 py-1.5 text-xs font-medium rounded-md transition-colors whitespace-nowrap shrink-0 ${
                      catalogCategory === key
                        ? 'bg-slate-800 text-slate-50'
                        : 'text-slate-400 hover:text-slate-200'
                    }`}
                  >
                    {label}
                  </button>
                ))}
              </div>

              <div className="relative w-full md:w-72">
                <Search className="w-4 h-4 text-slate-500 absolute left-3 top-1/2 -translate-y-1/2" />
                <input
                  type="text"
                  value={catalogSearch}
                  onChange={(e) => setCatalogSearch(e.target.value)}
                  placeholder="Filtrar modelo ou arquivo .gguf..."
                  className="w-full pl-9 pr-3 py-2 text-xs bg-slate-900 border border-slate-800 rounded-lg text-slate-100 placeholder:text-slate-500 focus:outline-none focus:border-emerald-500"
                />
              </div>
            </div>

            <div className="bg-slate-900/40 border border-slate-800 rounded-xl overflow-hidden">
              {filteredCatalog.length === 0 ? (
                <div className="p-10 text-center space-y-3">
                  <p className="text-sm text-slate-300">Nenhum preset corresponde ao filtro informado.</p>
                  <button
                    type="button"
                    onClick={() => {
                      setCatalogCategory('all');
                      setCatalogSearch('');
                    }}
                    className="px-4 py-2 text-xs font-medium bg-slate-800 text-slate-100 rounded-lg hover:bg-slate-700"
                  >
                    Limpar Filtros
                  </button>
                </div>
              ) : (
                <div className="overflow-x-auto">
                  <table className="w-full text-left border-collapse text-xs">
                    <thead>
                      <tr className="border-b border-slate-800 bg-slate-900/70 text-slate-400">
                        <th className="py-3 px-5 font-medium">Modelo</th>
                        <th className="py-3 px-4 font-medium">Arquivo GGUF / Base</th>
                        <th className="py-3 px-4 font-medium">Saída .llamafile</th>
                        <th className="py-3 px-4 font-medium text-right">Tamanho</th>
                        <th className="py-3 px-5 font-medium text-right">Ação</th>
                      </tr>
                    </thead>
                    <tbody className="divide-y divide-slate-800/70">
                      {filteredCatalog.map((m) => (
                        <tr key={m.id} className="hover:bg-slate-900/50 transition-colors">
                          <td className="py-3 px-5 font-medium text-slate-100">{m.label}</td>
                          <td className="py-3 px-4 font-mono text-slate-400">{m.modelFileName}</td>
                          <td className="py-3 px-4 font-mono text-slate-300">{m.outputLlamafileName}</td>
                          <td className="py-3 px-4 font-mono text-slate-300 text-right tabular-nums">
                            {m.sizeLabel}
                          </td>
                          <td className="py-3 px-5 text-right">
                            <button
                              type="button"
                              onClick={() => {
                                setSelectedPresetId(m.id);
                                setActiveTab('launcher');
                              }}
                              className="px-3 py-1 bg-slate-800 hover:bg-emerald-500 hover:text-slate-950 text-slate-200 font-medium rounded-md transition-colors whitespace-nowrap"
                            >
                              Configurar
                            </button>
                          </td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              )}
            </div>
          </div>
        )}

        {activeTab === 'source' && (
          <div className="grid grid-cols-1 lg:grid-cols-12 gap-6 items-start">
            <aside className="lg:col-span-4 bg-slate-900/50 border border-slate-800 rounded-xl overflow-hidden">
              <div className="p-4 border-b border-slate-800 space-y-3">
                <div className="flex items-center justify-between">
                  <span className="text-xs font-semibold text-slate-200 flex items-center gap-2">
                    <FolderTree className="w-4 h-4 text-emerald-400" />
                    Arquivos do Projeto Android
                  </span>
                  <span className="text-xs font-mono text-slate-400 tabular-nums">{sourceEntries.length}</span>
                </div>
                <input
                  type="text"
                  value={fileFilter}
                  onChange={(e) => setFileFilter(e.target.value)}
                  placeholder="Filtrar arquivo (.kt, .xml, .yml)..."
                  className="w-full px-3 py-1.5 text-xs bg-slate-950 border border-slate-700 rounded-lg text-slate-100 placeholder:text-slate-500 focus:outline-none focus:border-emerald-500"
                />
              </div>

              <div className="max-h-[540px] overflow-y-auto divide-y divide-slate-800/60">
                {filteredSourceFiles.map((f) => {
                  const isActive = f.path === activeSourceFile.path;
                  return (
                    <button
                      key={f.path}
                      type="button"
                      onClick={() => setSelectedFilePath(f.path)}
                      className={`w-full text-left px-4 py-2.5 text-xs flex items-center justify-between gap-2 transition-colors ${
                        isActive ? 'bg-slate-800 text-slate-50' : 'text-slate-400 hover:bg-slate-900 hover:text-slate-200'
                      }`}
                    >
                      <span className="font-mono truncate">{f.path}</span>
                      <span className="font-mono text-slate-500 shrink-0 tabular-nums">{f.lines}L</span>
                    </button>
                  );
                })}
              </div>
            </aside>

            <section className="lg:col-span-8 bg-slate-900/50 border border-slate-800 rounded-xl overflow-hidden">
              <div className="px-5 py-3.5 border-b border-slate-800 flex items-center justify-between gap-4">
                <div className="flex items-center gap-2 min-w-0">
                  <FileCode2 className="w-4 h-4 text-emerald-400 shrink-0" />
                  <span className="text-xs font-mono text-slate-200 truncate">{activeSourceFile.path}</span>
                  <span className="text-xs font-mono text-slate-500 shrink-0 tabular-nums">
                    · {activeSourceFile.lines} linhas
                  </span>
                </div>
                <button
                  type="button"
                  onClick={() => copyText('source-file', activeSourceFile.content)}
                  className="px-3 py-1.5 text-xs font-medium bg-slate-800 hover:bg-slate-700 text-slate-100 rounded-md transition-colors flex items-center gap-1.5 whitespace-nowrap shrink-0"
                >
                  {copiedId === 'source-file' ? (
                    <Check className="w-3.5 h-3.5 text-emerald-400" />
                  ) : (
                    <Copy className="w-3.5 h-3.5" />
                  )}
                  {copiedId === 'source-file' ? 'Copiado' : 'Copiar Arquivo'}
                </button>
              </div>
              <pre className="p-5 text-xs font-mono text-slate-200 overflow-x-auto max-h-[600px] leading-relaxed">
                {activeSourceFile.content}
              </pre>
            </section>
          </div>
        )}
      </main>
    </div>
  );
}
