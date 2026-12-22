<script setup>
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { uploadAdminAsset } from '../api/admin'

const props = defineProps({
  upload: { type: Object, default: () => ({}) },
  category: { type: String, default: 'BACKGROUND' },
  bizType: { type: String, default: '' },
  bizId: { type: String, default: '' },
  shape: { type: String, default: 'wide' },
  hint: { type: String, default: '支持 JPG / PNG / WebP，单文件不超过 10MB' }
})

const emit = defineEmits(['update:upload'])

const localPreviewUrl = ref('')
const currentFile = ref(null)
const currentFileName = ref('')
const busy = ref(false)
const localError = ref('')

const status = computed(() => props.upload?.status || 'idle')
const progress = computed(() => Math.max(0, Math.min(100, Number(props.upload?.progress) || 0)))
const previewSrc = computed(() => localPreviewUrl.value || props.upload?.previewUrl || '')
const fileName = computed(() => props.upload?.fileName || currentFileName.value || '')
const objectKey = computed(() => props.upload?.objectKey || '')
const errorText = computed(() => localError.value || props.upload?.error || '')

watch(
  () => props.upload,
  (next) => {
    const incomingFile = next?.fileName || ''
    if (incomingFile !== currentFileName.value) {
      revokeLocalPreview()
      currentFile.value = null
      currentFileName.value = incomingFile
    }
    if (next?.status !== 'error') {
      localError.value = ''
    }
  }
)

function revokeLocalPreview() {
  if (localPreviewUrl.value) {
    URL.revokeObjectURL(localPreviewUrl.value)
    localPreviewUrl.value = ''
  }
}

function setUploadState(patch) {
  emit('update:upload', {
    status: 'idle',
    progress: 0,
    objectKey: '',
    previewUrl: '',
    fileName: '',
    error: '',
    ...patch
  })
}

function validateFile(file) {
  if (!file) return '请选择图片文件'
  const name = String(file.name || '').toLowerCase()
  const type = String(file.type || '').toLowerCase()
  const allowedType = ['image/jpeg', 'image/png', 'image/webp'].includes(type)
  const allowedName = /\.(jpe?g|png|webp)$/.test(name)
  if (!allowedType && !allowedName) {
    return '仅支持 JPG、PNG、WebP 图片'
  }
  if (file.size > 10 * 1024 * 1024) {
    return '图片不能超过 10MB'
  }
  return ''
}

function handleChange(uploadFile) {
  if (busy.value) return
  const raw = uploadFile?.raw
  const invalid = validateFile(raw)
  if (invalid) {
    localError.value = invalid
    ElMessage.warning(invalid)
    setUploadState({ status: 'error', error: invalid })
    return
  }

  revokeLocalPreview()
  localPreviewUrl.value = URL.createObjectURL(raw)
  currentFile.value = raw
  currentFileName.value = raw.name
  localError.value = ''
  startUpload(raw)
}

async function startUpload(file) {
  const target = file || currentFile.value
  if (!target || busy.value) return
  busy.value = true
  localError.value = ''
  setUploadState({
    status: 'uploading',
    progress: 0,
    fileName: target.name
  })

  try {
    const result = await uploadAdminAsset(target, {
      category: props.category,
      bizType: props.bizType,
      bizId: props.bizId,
      onUploadProgress: (event) => {
        const total = Number(event?.total) || 0
        const loaded = Number(event?.loaded) || 0
        const percent = total > 0 ? Math.round((loaded * 100) / total) : Math.min(95, progress.value + 5)
        setUploadState({
          status: 'uploading',
          progress: Math.min(99, Math.max(1, percent)),
          fileName: target.name
        })
      }
    })
    if (!result?.objectKey || !result?.url) {
      throw new Error('上传返回缺少对象键或图片地址')
    }
    setUploadState({
      status: 'success',
      progress: 100,
      objectKey: result.objectKey,
      previewUrl: result.url,
      fileName: target.name
    })
    ElMessage.success('图片已上传 OSS 并写入留痕')
  } catch (error) {
    const message = error?.message || '图片上传失败，请重试'
    localError.value = message
    setUploadState({
      status: 'error',
      progress: progress.value,
      fileName: target.name,
      error: message
    })
  } finally {
    busy.value = false
  }
}

function retry() {
  if (!currentFile.value) {
    ElMessage.warning('请重新选择图片')
    return
  }
  startUpload(currentFile.value)
}

onBeforeUnmount(revokeLocalPreview)
</script>

<template>
  <div class="asset-upload">
    <div class="asset-upload__preview" :class="`asset-upload__preview--${shape}`">
      <img v-if="previewSrc" :src="previewSrc" alt="素材预览" />
      <div v-else class="asset-upload__empty">
        <el-icon :size="24"><PictureRounded /></el-icon>
        <span>尚未选择图片</span>
      </div>
      <div v-if="status === 'uploading'" class="asset-upload__mask">
        <span class="mono">{{ progress }}%</span>
      </div>
    </div>

    <div class="asset-upload__body">
      <div class="asset-upload__actions">
        <el-upload
          :auto-upload="false"
          :show-file-list="false"
          :disabled="busy"
          accept="image/jpeg,image/png,image/webp"
          :on-change="handleChange"
        >
          <el-button :disabled="busy" type="primary" plain>
            <el-icon><Upload /></el-icon>
            <span style="margin-left: 6px">{{ previewSrc ? '更换图片' : '选择图片' }}</span>
          </el-button>
        </el-upload>
        <el-button v-if="status === 'error' && currentFile" link type="primary" :disabled="busy" @click="retry">
          重试上传
        </el-button>
      </div>

      <div class="asset-upload__hint">{{ hint }}</div>

      <div v-if="fileName" class="asset-upload__file">
        <span class="ellipsis">{{ fileName }}</span>
        <el-tag v-if="status === 'success'" size="small" type="success" effect="light">已上传</el-tag>
        <el-tag v-else-if="status === 'uploading'" size="small" type="warning" effect="light">上传中</el-tag>
        <el-tag v-else-if="status === 'error'" size="small" type="danger" effect="light">失败</el-tag>
      </div>

      <el-progress
        v-if="status === 'uploading'"
        :percentage="progress"
        :stroke-width="6"
        :show-text="false"
      />

      <el-alert
        v-if="status === 'error' && errorText"
        type="error"
        :title="errorText"
        :closable="false"
        show-icon
      />

      <div v-if="objectKey" class="asset-upload__key mono ellipsis" :title="objectKey">
        objectKey：{{ objectKey }}
      </div>
    </div>
  </div>
</template>

<style scoped>
.asset-upload {
  display: grid;
  grid-template-columns: 168px minmax(0, 1fr);
  gap: 14px;
  width: 100%;
  align-items: start;
}

.asset-upload__preview {
  position: relative;
  overflow: hidden;
  border: 1px solid var(--c-border);
  background: var(--c-bg-soft, #f5f6f6);
}

.asset-upload__preview--wide {
  aspect-ratio: 4 / 3;
}

.asset-upload__preview--square {
  aspect-ratio: 1;
}

.asset-upload__preview img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}

.asset-upload__preview--square img {
  object-fit: contain;
  background:
    linear-gradient(45deg, #eef2f2 25%, transparent 25%),
    linear-gradient(-45deg, #eef2f2 25%, transparent 25%),
    linear-gradient(45deg, transparent 75%, #eef2f2 75%),
    linear-gradient(-45deg, transparent 75%, #eef2f2 75%);
  background-size: 14px 14px;
  background-position: 0 0, 0 7px, 7px -7px, -7px 0;
}

.asset-upload__empty {
  width: 100%;
  height: 100%;
  min-height: 96px;
  display: grid;
  place-items: center;
  align-content: center;
  gap: 6px;
  color: var(--c-text-mute);
  font-size: 12px;
  background: linear-gradient(135deg, #eef4f3, #f8f4ec);
}

.asset-upload__mask {
  position: absolute;
  inset: 0;
  display: grid;
  place-items: center;
  color: #fff;
  font-size: 18px;
  background: rgba(39, 51, 50, 0.45);
}

.asset-upload__body {
  display: flex;
  flex-direction: column;
  gap: 8px;
  min-width: 0;
}

.asset-upload__actions {
  display: flex;
  align-items: center;
  gap: 8px;
}

.asset-upload__hint {
  color: var(--c-text-mute);
  font-size: 12px;
  line-height: 1.5;
}

.asset-upload__file {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
  font-size: 12px;
}

.asset-upload__file > span {
  flex: 1;
  min-width: 0;
}

.asset-upload__key {
  color: var(--c-text-mute);
  font-size: 11px;
}
</style>
