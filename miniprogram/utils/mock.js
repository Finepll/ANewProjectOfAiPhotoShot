/**
 * 演示用数据 —— 正式环境由服务端下发（F-SRV-02 模板素材与端侧模型包下发）
 */

/* ---------------- F-STU-01 影棚背景模板 ---------------- */
const STUDIO_TEMPLATES = [
  {
    id: 'ST-01',
    name: '海边花篱',
    scene: '海岸石阶 · 花影',
    tags: ['写真', '清新'],
    size: '本地 · 153 KB',
    hot: true,
    bg: {
      type: 'image',
      src: '/assets/picture-back/coast-fence.jpg',
      from: '#BFD7E3',
      to: '#7FA6B8'
    },
    light: '自然光'
  },
  {
    id: 'ST-02',
    name: '海岸公路',
    scene: '公路海景 · 通透',
    tags: ['写真', '氛围'],
    size: '本地 · 170 KB',
    hot: true,
    bg: {
      type: 'image',
      src: '/assets/picture-back/coast-road.jpg',
      from: '#9CC9E2',
      to: '#6E9FB9'
    },
    light: '日光'
  },
  {
    id: 'ST-03',
    name: '海上石堤',
    scene: '浅滩石堤 · 冷调',
    tags: ['极简', '质感'],
    size: '本地 · 111 KB',
    hot: false,
    bg: {
      type: 'image',
      src: '/assets/picture-back/coast-bridge.jpg',
      from: '#CFE4EC',
      to: '#9AB9C6'
    },
    light: '天光'
  },
  {
    id: 'ST-04',
    name: '黄昏街口',
    scene: '小镇花窗 · 暖调',
    tags: ['复古', '街拍'],
    size: '本地 · 169 KB',
    hot: true,
    bg: {
      type: 'image',
      src: '/assets/picture-back/town-dusk.jpg',
      from: '#EAD9C9',
      to: '#B98C72'
    },
    light: '暖光'
  },
  {
    id: 'ST-05',
    name: '梧桐街道',
    scene: '林荫街道 · 自然光',
    tags: ['青春', '街拍'],
    size: '本地 · 227 KB',
    hot: false,
    bg: {
      type: 'image',
      src: '/assets/picture-back/town-plane.jpg',
      from: '#DCE8D8',
      to: '#8FA47C'
    },
    light: '树影光'
  },
  {
    id: 'ST-06',
    name: '蓝调布艺',
    scene: '针织布艺 · 柔光',
    tags: ['写真', '柔光'],
    size: '本地 · 109 KB',
    hot: false,
    bg: {
      type: 'image',
      src: '/assets/picture-back/knit-blue.jpg',
      from: '#D6E4EE',
      to: '#A9BECF'
    },
    light: '柔光'
  }
]

/* ---------------- F-ID-01 证件照规格库与智能推荐 ---------------- */
const ID_SPECS = [
  { id: 'SP-1', name: '一寸', mm: '25 × 35 mm', px: '295 × 413', ratio: 295 / 413, headRatio: 0.63, usage: ['简历', '报名表'], tone: '#438EDB' },
  { id: 'SP-2', name: '二寸', mm: '35 × 49 mm', px: '413 × 579', ratio: 413 / 579, headRatio: 0.6, usage: ['资格证', '档案'], tone: '#438EDB' },
  { id: 'SP-3', name: '小一寸', mm: '22 × 32 mm', px: '260 × 378', ratio: 260 / 378, headRatio: 0.65, usage: ['驾驶证'], tone: '#438EDB' },
  { id: 'SP-4', name: '大一寸', mm: '33 × 48 mm', px: '390 × 567', ratio: 390 / 567, headRatio: 0.6, usage: ['护照', '签证'], tone: '#438EDB' },
  { id: 'SP-5', name: '小二寸', mm: '35 × 45 mm', px: '413 × 531', ratio: 413 / 531, headRatio: 0.61, usage: ['社保', '医保'], tone: '#438EDB' },
  { id: 'SP-6', name: '简历照（横版）', mm: '自定义', px: '600 × 600', ratio: 1, headRatio: 0.55, usage: ['社交头像', '简历头像'], tone: '#A79A8A' }
]

/** 用途 → 规格 的推荐映射（演示规则，正式环境由端侧规则/服务端推荐） */
const SPEC_RECOMMEND = {
  简历: 'SP-1',
  简历头像: 'SP-6',
  报名表: 'SP-1',
  资格证: 'SP-2',
  档案: 'SP-2',
  驾驶证: 'SP-3',
  护照: 'SP-4',
  签证: 'SP-4',
  社保: 'SP-5',
  医保: 'SP-5',
  社交头像: 'SP-6'
}

/** 证件照底色（自定义取色仅对非正式场景开放） */
const ID_BACKDROPS = [
  { key: 'blue', name: '标准蓝', color: '#438EDB', formal: true },
  { key: 'white', name: '标准白', color: '#FFFFFF', formal: true },
  { key: 'red', name: '标准红', color: '#D03B36', formal: true },
  { key: 'gray', name: '浅灰', color: '#D9DEE3', formal: true },
  { key: 'cream', name: '暖米（自定义）', color: '#FCF7DF', formal: false },
  { key: 'tan', name: '驼色（自定义）', color: '#A79A8A', formal: false }
]

/* ---------------- F-EDT-02 本机滤镜与主题风格包 ---------------- */
const THEME_PACKS = [
  { id: 'TH-0', name: '原图', desc: '不叠加风格', filter: 'none', tint: '#000000', alpha: 0, tag: '基础', sample: '/assets/human-face/facefemale.jpg' },
  { id: 'TH-1', name: '暖阳', desc: '暖调 · 提升肤色', filter: 'none', tint: '#DFB199', alpha: 0.16, tag: '人像', sample: '/assets/human-face/facefemale.jpg' },
  { id: 'TH-2', name: '冷调', desc: '清冷 · 通透', filter: 'none', tint: '#C7D3DB', alpha: 0.22, tag: '商务', sample: '/assets/human-face/facemale.jpg' },
  { id: 'TH-3', name: '黑白', desc: '灰度 · 高质感', filter: 'grayscale(1)', tint: '#000000', alpha: 0, tag: '经典', sample: '/assets/human-face/facemale.jpg' },
  { id: 'TH-4', name: '胶片', desc: '颗粒 · 低饱和', filter: 'sepia(0.35) saturate(1.15)', tint: '#A79A8A', alpha: 0.12, tag: '氛围', sample: '/assets/human-face/facefemale.jpg' },
  { id: 'TH-5', name: '像素风', desc: '马赛克 · 复古', filter: 'contrast(1.15) saturate(1.2)', pixel: 14, tag: '趣味', sample: '/assets/human-face/facemale.jpg' },
  { id: 'TH-6', name: '柔焦', desc: '柔光 · 朦胧', filter: 'blur(1.2px)', tint: '#FCF7DF', alpha: 0.18, tag: '写真', sample: '/assets/human-face/facefemale.jpg' },
  { id: 'TH-7', name: '锐化描边', desc: '边缘强化', filter: 'contrast(1.18) saturate(1.1)', tint: '#000000', alpha: 0, tag: '风格化', sample: '/assets/human-face/facemale.jpg' }
]

/* ---------------- F-EDT-01 贴纸素材 ---------------- */
const STICKERS = [
  { id: 'SK-00', name: '图像贴纸 01', image: '/assets/stickers/sticker00.png', pack: '图像贴纸', x: 0.2, y: 0.24, scale: 0.16 },
  { id: 'SK-01', name: '图像贴纸 02', image: '/assets/stickers/sticker01.png', pack: '图像贴纸', x: 0.74, y: 0.2, scale: 0.16 },
  { id: 'SK-02', name: '图像贴纸 03', image: '/assets/stickers/sticker02.png', pack: '图像贴纸', x: 0.22, y: 0.7, scale: 0.16 },
  { id: 'SK-03', name: '图像贴纸 04', image: '/assets/stickers/sticker03.png', pack: '图像贴纸', x: 0.78, y: 0.66, scale: 0.16 },
  { id: 'SK-04', name: '图像贴纸 05', image: '/assets/stickers/sticker04.png', pack: '图像贴纸', x: 0.3, y: 0.42, scale: 0.16 },
  { id: 'SK-05', name: '图像贴纸 06', image: '/assets/stickers/sticker05.png', pack: '图像贴纸', x: 0.68, y: 0.46, scale: 0.16 },
  { id: 'SK-06', name: '图像贴纸 07', image: '/assets/stickers/sticker06.png', pack: '图像贴纸', x: 0.5, y: 0.78, scale: 0.16 }
]

/* ---------------- 拍照引导（F-CAP-01） ---------------- */
const CAPTURE_GUIDES = [
  { key: 'center', text: '人像居中，头顶留出约 1/5 空间' },
  { key: 'head', text: '头部占画面 55% ~ 65%，肩线保持水平' },
  { key: 'light', text: '面向光源，避免背光与顶光直射' },
  { key: 'face', text: '摘掉口罩与帽子，保持表情自然' }
]

/* ---------------- F-CAP-03 端侧质检项 ---------------- */
const QUALITY_CHECKS = [
  { key: 'size', name: '分辨率', desc: '长边 ≥ 1200px' },
  { key: 'light', name: '亮度', desc: '不过暗 / 不过曝' },
  { key: 'face', name: '人脸', desc: '检测到 1 张清晰人脸' },
  { key: 'multi', name: '多人脸', desc: '画面中无其他人脸' }
]

/* ---------------- F-STU-02 多模型能力编排（大模型中枢拆解） ---------------- */
const PIPELINE_STEPS = [
  { key: 'llm', title: '意图理解', desc: '大模型解析「暖光影棚 + 学士服 + 柔焦」', cost: 6 },
  { key: 'matte', title: '人像分割', desc: '调用分割模型生成人像 alpha 通道', cost: 22 },
  { key: 'compose', title: '影棚合成', desc: '按模板光影参数合成到幕布层', cost: 16 },
  { key: 'face', title: '人脸保真', desc: '人脸区域回贴，保持五官细节', cost: 12 },
  { key: 'style', title: '风格化', desc: '按风格包应用滤镜与颗粒', cost: 9 }
]

/* ---------------- F-PAY-01 会员与增值规格 ---------------- */
const PLANS = [
  {
    id: 'PL-M',
    name: '月卡',
    price: 19,
    origin: 29,
    duration: '30 天',
    tag: '尝鲜',
    benefits: ['每日 5 张免费额度', '高清无水印导出', '端侧模型包全量下发']
  },
  {
    id: 'PL-Q',
    name: '季卡',
    price: 49,
    origin: 87,
    duration: '90 天',
    tag: '推荐',
    recommend: true,
    benefits: ['每日 5 张免费额度', '高清无水印导出', '影棚模板全解锁', '云增强 20 次/月']
  },
  {
    id: 'PL-Y',
    name: '年卡',
    price: 149,
    origin: 348,
    duration: '365 天',
    tag: '最划算',
    benefits: ['每日 5 张免费额度', '高清无水印导出', '影棚模板全解锁', '云增强 20 次/月', '新主题包优先体验']
  },
  {
    id: 'PL-P10',
    name: '单次包 · 10 张',
    price: 9.9,
    origin: 19.9,
    duration: '90 天有效',
    tag: '按次',
    benefits: ['10 张云增强额度', '高清无水印导出']
  }
]

/* ---------------- 隐私看板（F-ACC-03） ---------------- */
const PRIVACY_ITEMS = [
  { key: 'photo', name: '拍摄原图', where: '本机临时目录', keep: '生成完成即释放', risk: '低' },
  { key: 'work', name: '成品作品', where: '小程序本地存储', keep: '由你手动删除', risk: '低' },
  { key: 'draft', name: '编辑草稿', where: '小程序本地存储', keep: '最多保留 20 条', risk: '低' },
  { key: 'face', name: '人脸特征', where: '默认不保存', keep: '关闭后立即清除', risk: '高（默认关闭）' },
  { key: 'cloud', name: '云增强上行文件', where: '云端临时桶', keep: '回传后即时删除', risk: '中（需显式授权）' }
]

/* ---------------- 演示种子数据 ---------------- */
const SEED_QUOTA = 5

const SEED_WORKS = [
  {
    id: 'WK-DEMO-1',
    title: '雾蓝影棚 · 证件照',
    type: 'idphoto',
    source: '端侧生成',
    createdAt: '2026-10-10 20:14',
    demo: true,
    bg: { type: 'linear', from: '#DCE6EC', to: '#9FB3BF', angle: 140 },
    spec: '一寸 · 标准蓝底',
    size: '295 × 413'
  },
  {
    id: 'WK-DEMO-2',
    title: '暖光影棚 · 写真',
    type: 'studio',
    source: '端侧生成',
    createdAt: '2026-10-09 19:02',
    demo: true,
    bg: { type: 'linear', from: '#F3E3CE', to: '#C9A882', angle: 140 },
    theme: '暖阳',
    size: '1080 × 1440'
  }
]

const SEED_ORDERS = [
  {
    id: 'AP202610092013',
    planName: '季卡',
    amount: 49,
    status: '已支付',
    channel: '微信支付',
    tradeNo: '4200002288202610920',
    createdAt: '2026-10-09 20:13',
    delivered: true
  },
  {
    id: 'AP202610081021',
    planName: '单次包 · 10 张',
    amount: 9.9,
    status: '已关闭',
    channel: '微信支付',
    tradeNo: '-',
    createdAt: '2026-10-08 10:21',
    delivered: false
  }
]

module.exports = {
  STUDIO_TEMPLATES,
  ID_SPECS,
  SPEC_RECOMMEND,
  ID_BACKDROPS,
  THEME_PACKS,
  STICKERS,
  CAPTURE_GUIDES,
  QUALITY_CHECKS,
  PIPELINE_STEPS,
  PLANS,
  PRIVACY_ITEMS,
  SEED_QUOTA,
  SEED_WORKS,
  SEED_ORDERS
}
