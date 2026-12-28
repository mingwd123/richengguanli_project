<script setup>
import { onMounted, onUnmounted, ref } from 'vue'
import { API_BASE } from '../api/http'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useAdminStore } from '../stores/admin'

const store = useAdminStore()
const enabled = ref(false)
const rows = ref([])
const page = ref(1)
const more = ref(false)
const keyword = ref('')
const pending = ref(false)
const error = ref('')
const selected = ref(null)
const comments = ref([])
const commentPage = ref(1)
const moreComments = ref(false)
let commentSequence = 0
const section = ref('posts')
const reports = ref([])
const reportPage = ref(1)
const reportMore = ref(false)
const imageUrl = ref('')
const evidenceRow = ref(null)
const imageReady = ref(false)
const imageLabels = { approved: '已公开', pending: '待审核', rejected: '未通过' }
let sequence = 0
function clearImage() {
  imageReady.value = false
  if (imageUrl.value) URL.revokeObjectURL(imageUrl.value)
  imageUrl.value = ''
}
function closeDetail() {
  commentSequence++
  selected.value = null
  evidenceRow.value = null
  clearImage()
}
onUnmounted(closeDetail)

async function loadReports(next = 1) {
  const current = ++sequence
  pending.value = true
  error.value = ''
  try {
    const result = await store.request(['appeals', 'reviewed'].includes(section.value)
      ? '/admin/community/appeals?reviewed=' + (section.value === 'reviewed') + '&page=' + next
      : '/admin/community/reports?pending=' + (section.value === 'pending') + '&page=' + next)
    if (current !== sequence) return
    reports.value = result.items
    reportPage.value = next
    reportMore.value = result.more
  } catch (e) { if (current === sequence) error.value = e.message || '列表加载失败' }
  finally { if (current === sequence) pending.value = false }
}
function switchSection() {
  reports.value = []
  keyword.value = ''
  if (section.value === 'posts' || section.value === 'images') void load()
  else void loadReports()
}
const caseLabels = { post: '帖子下架', comment: '评论隐藏', mute: '社区禁言' }
async function review(row, approve) {
  const action = approve ? (row.kind === 'mute' ? '解除禁言' : '恢复内容') : '维持原决定'
  try {
    const { value } = await ElMessageBox.prompt('回复将展示给申诉人，请勿透露举报人信息。', action + ' · 申诉 #' + row.id, {
      inputType: 'textarea', confirmButtonText: action, cancelButtonText: '取消',
      inputValidator: text => (text?.trim() && text.length <= 500) || '请填写 1 至 500 字的复核说明'
    })
    pending.value = true
    await store.request('/admin/community/appeals/' + row.id, {
      method: 'PUT', body: JSON.stringify({ approve, reply: value.trim() })
    })
    ElMessage.success('复核完成')
    await loadReports(reports.value.length === 1 && reportPage.value > 1 ? reportPage.value - 1 : reportPage.value)
  } catch (e) { if (e !== 'cancel' && e !== 'close') ElMessage.error(e.message || '复核失败') }
  finally { pending.value = false }
}
async function resolveReport(row, action) {
  const labels = { dismissed: '驳回举报', hidden: '确认违规并隐藏内容', confirmed: '仅确认举报时的版本违规，不下架当前内容', mute: '社区禁言 7 天', unmute: '解除社区禁言' }
  try { await ElMessageBox.confirm('对「' + row.author + '」执行「' + labels[action] + '」？', '处理举报', { type: 'warning' }) }
  catch { return }
  pending.value = true
  try {
    await store.request('/admin/community/reports/' + row.id + '?action=' + action, { method: 'PUT' })
    ElMessage.success('处理成功')
    await loadReports(reports.value.length === 1 && reportPage.value > 1 && section.value === 'pending' ? reportPage.value - 1 : reportPage.value)
  } catch (e) { ElMessage.error(e.message || '处理失败') }
  finally { pending.value = false }
}
async function changeComment(item) {
  try { await ElMessageBox.confirm(item.hidden ? '恢复展示这条评论？' : '隐藏这条评论？', '评论管理') }
  catch { return }
  try {
    await store.request('/admin/community/comments/' + item.id + '/hidden?hidden=' + !item.hidden, { method: 'PUT' })
    item.hidden = !item.hidden
    if (selected.value) selected.value.comments += item.hidden ? -1 : 1
  } catch (e) { ElMessage.error(e.message || '操作失败') }
}
async function viewReported(row) {
  try { await show(await store.request('/admin/community/posts/' + row.post)) }
  catch (e) { ElMessage.error(e.message || '原帖不可见') }
}

async function viewEvidence(row) {
  const seq = ++commentSequence
  clearImage()
  evidenceRow.value = row
  try {
    const response = await fetch(API_BASE + '/admin/community/reports/' + row.id + '/image',
      { headers: { Authorization: 'Bearer ' + store.token }, cache: 'no-store' })
    if (!response.ok) throw new Error(response.status === 404 ? '图片证据已过期或不可用' : '读取图片证据失败')
    const blob = await response.blob()
    if (seq === commentSequence) imageUrl.value = URL.createObjectURL(blob)
  } catch (e) {
    if (seq !== commentSequence) return
    closeDetail()
    ElMessage.error(e.message)
  }
}

async function reviewImage(approve) {
  const post = selected.value
  if (!post || pending.value || !imageReady.value) return
  let note
  try {
    if (approve) {
      await ElMessageBox.confirm('审核通过后，所有能看到此帖的用户都能看到该图片。', '公开这张配图？',
        { confirmButtonText: '确认公开', cancelButtonText: '取消' })
    } else {
      const result = await ElMessageBox.prompt('作者会看到这段说明，可根据说明更换配图。', '配图不通过', {
        inputType: 'textarea', confirmButtonText: '确认不通过', cancelButtonText: '取消',
        inputValidator: text => (text?.trim() && text.length <= 300) || '请填写 1 至 300 字的原因'
      })
      note = result.value.trim()
    }
  } catch { return }
  if (post !== selected.value) return
  pending.value = true
  try {
    await store.request('/admin/community/posts/' + post.id + '/image', {
      method: 'PUT', body: JSON.stringify({ revision: post.revision, approve, note })
    })
    ElMessage.success(approve ? '配图已公开' : '已告知作者未通过原因')
    closeDetail()
    await load(section.value === 'images' && rows.value.length === 1 ? Math.max(1, page.value - 1) : page.value)
  } catch (e) { ElMessage.error(e.message || '审核失败') }
  finally { pending.value = false }
}

async function load(next = 1) {
  const current = ++sequence
  pending.value = true
  error.value = ''
  try {
    const query = new URLSearchParams({ keyword: keyword.value.trim(), page: String(next) })
    if (section.value === 'images') query.set('pendingImages', 'true')
    const data = await store.request('/admin/community?' + query)
    if (current !== sequence) return
    enabled.value = data.enabled
    rows.value = data.posts.items
    more.value = data.posts.more
    page.value = next
  } catch (e) {
    if (current === sequence) error.value = e.message || '加载失败'
  } finally { if (current === sequence) pending.value = false }
}

async function feature(row) {
  pending.value = true
  try {
    await store.request('/admin/community/posts/' + row.id + '/featured?active=' + !row.featured + '&revision=' + row.revision,
      { method: 'PUT' })
    row.featured = !row.featured
    ElMessage.success(row.featured ? '已加入精选' : '已取消精选')
  } catch (e) { ElMessage.error(e.message || '操作失败') }
  finally { pending.value = false }
}

async function change(post) {
  const hide = post?.state === 'published'
  const action = post ? (hide ? '下架' : '恢复') : (enabled.value ? '关闭' : '开放')
  const message = post ? '确认' + action + '帖子《' + post.title + '》及其讨论？'
    : enabled.value ? '关闭后用户无法访问社区，已有内容和导入的个人日程会保留。'
    : '开启后所有登录用户均可浏览、发布和导入计划。当前版本适用于受控内测，确认开放？'
  try { await ElMessageBox.confirm(message, action + (post ? '帖子' : '社区'), { type: 'warning' }) }
  catch { return }
  pending.value = true
  try {
    const path = post ? '/posts/' + post.id + '/hidden?hidden=' + hide : '/settings?enabled=' + !enabled.value
    await store.request('/admin/community' + path, { method: 'PUT' })
    selected.value = null
    ElMessage.success('已' + action)
    await load(page.value)
  } catch (e) { ElMessage.error(e.message || '操作失败') }
  finally { pending.value = false }
}

async function show(post, next = 1) {
  const seq = ++commentSequence
  if (next === 1) {
    selected.value = post
    clearImage()
    if (post.hasImage) {
      try {
        const response = await fetch(API_BASE + '/admin/community/posts/' + post.id + '/image',
          { headers: { Authorization: 'Bearer ' + store.token } })
        if (!response.ok) throw new Error()
        const blob = await response.blob()
        if (seq !== commentSequence) return
        imageUrl.value = URL.createObjectURL(blob)
      } catch { ElMessage.warning('图片加载失败') }
    }
    comments.value = []
    moreComments.value = false
  }
  try {
    const data = await store.request('/admin/community/posts/' + post.id + '/comments?page=' + next)
    if (seq !== commentSequence) return
    comments.value.push(...data.items)
    commentPage.value = next
    moreComments.value = data.more
  } catch (e) { ElMessage.error(e.message || '讨论加载失败') }
}

onMounted(() => load())
</script>

<template>
  <div class="resource-page">
    <header class="topbar">
      <div><h1>社区管理</h1><p>审核帖子、计划和讨论。下架不会影响用户已导入的日程。</p></div>
      <div class="controls">
        <span>开放社区</span>
        <el-switch :model-value="enabled" :disabled="!store.isSuperAdmin || pending || !!error" @change="change(null)" />
        <small v-if="!store.isSuperAdmin">仅超级管理员可切换</small>
      </div>
    </header>
    <el-radio-group v-model="section" :disabled="pending" @change="switchSection">
      <el-radio-button value="posts">帖子与评论</el-radio-button>
      <el-radio-button value="images">配图审核</el-radio-button>
      <el-radio-button value="pending">待处理举报</el-radio-button>
      <el-radio-button value="resolved">处理记录</el-radio-button>
      <el-radio-button value="appeals">待复核申诉</el-radio-button>
      <el-radio-button value="reviewed">申诉记录</el-radio-button>
    </el-radio-group>
    <el-card v-if="section !== 'posts' && section !== 'images'" shadow="never">
      <el-alert v-if="error" type="error" :title="error" :closable="false" />
      <el-table v-if="section === 'appeals' || section === 'reviewed'" v-loading="pending" :data="reports" empty-text="暂无申诉">
        <el-table-column label="原处置" width="160"><template #default="{ row }">
          <strong>{{ caseLabels[row.kind] }} #{{ row.target }}</strong>
          <div>用户 #{{ row.subject }}</div>
          <el-button v-if="row.post" link type="primary" @click="viewReported(row)">查看原帖</el-button>
        </template></el-table-column>
        <el-table-column label="内容或禁言截止时间" min-width="160"><template #default="{ row }">
          {{ row.until ? new Date(row.until).toLocaleString() : row.summary }}
        </template></el-table-column>
        <el-table-column prop="reason" label="申诉理由" min-width="210" />
        <el-table-column label="提交时间" width="170"><template #default="{ row }">{{ new Date(row.submittedAt).toLocaleString() }}</template></el-table-column>
        <el-table-column v-if="section === 'reviewed'" label="复核结果" min-width="210"><template #default="{ row }">
          <strong>{{ row.state === 'approved' ? '申诉通过' : '维持原决定' }}</strong>
          <div>{{ row.reply }}</div>
          <small>{{ new Date(row.reviewedAt).toLocaleString() }}</small>
        </template></el-table-column>
        <el-table-column v-else label="复核决定" width="190"><template #default="{ row }">
          <el-button link type="primary" :disabled="pending" @click="review(row, true)">{{ row.kind === 'mute' ? '解除禁言' : '恢复内容' }}</el-button>
          <el-button link :disabled="pending" @click="review(row, false)">维持原决定</el-button>
        </template></el-table-column>
      </el-table>
      <el-table v-else v-loading="pending" :data="reports" empty-text="暂无举报">
        <el-table-column label="举报对象" width="150"><template #default="{ row }">
          <strong>{{ row.author }}</strong>
          <div>{{ row.comment ? '评论 #' + row.comment : '帖子 #' + row.post }}</div>
          <el-tag v-if="row.previousVersion" type="warning" size="small">已编辑或撤回</el-tag>
        </template></el-table-column>
        <el-table-column prop="reason" label="举报原因" min-width="155" />
        <el-table-column prop="evidence" label="举报时的文字" min-width="190" show-overflow-tooltip />
        <el-table-column label="举报时的图片" width="132"><template #default="{ row }">
          <el-button v-if="row.imageAvailable" link type="primary" @click="viewEvidence(row)">查看留存图</el-button>
          <span v-else>{{ row.capturedImage ? '已过期' : '无留存图' }}</span>
        </template></el-table-column>
        <el-table-column label="提交时间" width="165"><template #default="{ row }">{{ new Date(row.createdAt).toLocaleString() }}</template></el-table-column>
        <el-table-column label="处理" min-width="210"><template #default="{ row }">
          <el-button type="primary" link @click="viewReported(row)">原帖</el-button>
          <template v-if="row.state === 'pending'">
            <el-button link @click="resolveReport(row, 'dismissed')">驳回</el-button>
            <el-button v-if="row.previousVersion" type="danger" link @click="resolveReport(row, 'confirmed')">确认旧版违规</el-button>
            <el-button v-else type="danger" link @click="resolveReport(row, 'hidden')">确认并隐藏</el-button>
          </template>
          <template v-else-if="row.state === 'hidden' || row.state === 'confirmed'">
            {{ row.state === 'confirmed' ? '旧版违规' : '已确认违规' }}
            <el-button type="danger" link @click="resolveReport(row, row.muted ? 'unmute' : 'mute')">{{ row.muted ? '解除禁言' : '禁言 7 天' }}</el-button>
          </template>
          <span v-else>已驳回</span>
        </template></el-table-column>
      </el-table>
      <div class="controls">
        <el-button :disabled="pending || reportPage === 1" @click="loadReports(reportPage - 1)">上一页</el-button>
        第 {{ reportPage }} 页
        <el-button :disabled="pending || !reportMore" @click="loadReports(reportPage + 1)">下一页</el-button>
        <el-button :disabled="pending" @click="loadReports(reportPage)">刷新</el-button>
      </div>
    </el-card>
    <el-card v-else shadow="never">
      <el-alert v-if="section === 'images'" title="配图通过审核后才公开。请检查敏感内容和个人隐私，未通过时填写给作者的修改建议。" type="info" :closable="false" />
      <form class="controls" @submit.prevent="load()">
        <el-input v-model="keyword" maxlength="80" placeholder="搜索标题或正文" clearable style="max-width:360px" />
        <el-button type="primary" native-type="submit" :disabled="pending">查询</el-button>
      </form>
      <el-alert v-if="error" type="error" :title="error" :closable="false" />
      <el-table v-else v-loading="pending" :data="rows" :empty-text="section === 'images' ? '暂无待审核配图' : '暂无帖子'">
        <el-table-column prop="title" label="标题" min-width="200" show-overflow-tooltip />
        <el-table-column prop="author" label="作者" show-overflow-tooltip />
        <el-table-column prop="category" label="分类" />
        <el-table-column label="配图" width="100"><template #default="{ row }">
          <el-tag v-if="row.imageState" :type="row.imageState === 'pending' ? 'warning' : row.imageState === 'approved' ? 'success' : 'info'">{{ imageLabels[row.imageState] }}</el-tag>
          <span v-else>—</span>
        </template></el-table-column>
        <el-table-column label="计划"><template #default="{ row }">{{ row.items.length }} 项</template></el-table-column>
        <el-table-column prop="comments" label="评论" />
        <el-table-column label="状态"><template #default="{ row }">{{ row.state === 'hidden' ? '已下架' : '可见' }}</template></el-table-column>
        <el-table-column label="操作" width="215">
          <template #default="{ row }">
            <el-button link type="primary" @click="show(row)">{{ section === 'images' ? '审核配图' : '详情' }}</el-button>
            <el-button v-if="row.state === 'published'" link type="primary" :disabled="pending" @click="feature(row)">{{ row.featured ? '取消精选' : '精选' }}</el-button>
            <el-button link :type="row.state === 'hidden' ? 'success' : 'danger'" @click="change(row)">
              {{ row.state === 'hidden' ? '恢复' : '下架' }}
            </el-button>
          </template>
        </el-table-column>
      </el-table>
      <div class="controls">
        <el-button :disabled="pending || page === 1" @click="load(page - 1)">上一页</el-button>
        第 {{ page }} 页
        <el-button :disabled="pending || !more" @click="load(page + 1)">下一页</el-button>
      </div>
    </el-card>
    <el-drawer :model-value="!!evidenceRow" title="举报时的配图" size="min(560px, 95vw)" @close="closeDetail">
      <section v-if="evidenceRow">
        <strong>举报 #{{ evidenceRow.id }} · 帖子 #{{ evidenceRow.post }} · 第 {{ evidenceRow.postRevision }} 版</strong>
        <p>{{ evidenceRow.evidence }}</p>
        <img v-if="imageUrl" :src="imageUrl" alt="举报时留存的配图" style="max-width:100%" />
        <p v-else>正在读取留存图…</p>
        <small>{{ evidenceRow.imageExpiresAt ? '留存至 ' + new Date(evidenceRow.imageExpiresAt).toLocaleString() : '举报处理中，图片按举报版本保留。' }}</small>
        <p>原帖可能已经修改。处置前请核对当前版本。此次查阅已计入操作日志。</p>
      </section>
    </el-drawer>
    <el-drawer :model-value="!!selected" title="帖子详情" size="min(560px, 95vw)" @close="closeDetail">
      <section v-if="selected">
        <h2>{{ selected.title }}</h2>
        <small>{{ selected.author }} · {{ new Date(selected.createdAt).toLocaleString() }}</small>
        <p>{{ selected.content }}</p>
        <img v-if="imageUrl" :src="imageUrl" alt="帖子图片" style="max-width:100%" @load="imageReady = true" />
        <div v-if="selected.imageState === 'pending' && selected.state === 'published'" class="controls">
          <el-button type="primary" :disabled="pending || !imageReady" @click="reviewImage(true)">通过并公开</el-button>
          <el-button :disabled="pending || !imageReady" @click="reviewImage(false)">不通过</el-button>
        </div>
        <p v-else-if="selected.imageNote">未通过原因　{{ selected.imageNote }}</p>
        <p v-for="(item, i) in selected.items" :key="i">第 {{ item.day }} 天 {{ item.time }} · {{ item.title }} · {{ item.minutes }} 分钟 · 疲劳 {{ item.level }} 级</p>
        <el-divider>讨论（{{ selected.comments }}）</el-divider>
        <p v-for="item in comments" :key="item.id"><strong>#{{ item.id }} {{ item.author }}</strong>
          <span v-if="item.replyTo"> 回复 #{{ item.replyTo }}</span>　{{ item.content }}
          <el-button link :type="item.hidden ? 'success' : 'danger'" @click="changeComment(item)">{{ item.hidden ? '恢复评论' : '隐藏评论' }}</el-button>
        </p>
        <el-button v-if="moreComments" @click="show(selected, commentPage + 1)">更多评论</el-button>
      </section>
    </el-drawer>
  </div>
</template>

<style scoped>
.controls { display:flex; align-items:center; gap:10px; margin-block:14px }
section { overflow-wrap:anywhere }
section p { white-space:pre-wrap; line-height:1.75 }
</style>
