// @vitest-environment jsdom
import { beforeEach, expect, it, vi } from 'vitest'
import { createPinia } from 'pinia'
import { mount, flushPromises } from '@vue/test-utils'
import { createMemoryHistory, createRouter } from 'vue-router'
import MobileCommunity from '@/views/CommunityPage.vue'
import { communityClientKey } from '@web/stores/communityClient'

beforeEach(() => localStorage.clear())

async function screen(postFields: Record<string, unknown> = {}, importSucceeds=false) {
  const router = createRouter({ history: createMemoryHistory(), routes: [
    { path: '/teams', component: { template:'<div />' } }, { path: '/teams/:id', component: { template:'<div />' } },
    { path: '/community', component: MobileCommunity }, { path: '/schedule', component: { template:'<div />' } }, { path: '/notifications', component: { template: '<div />' } }, { path: '/mine', component: { template: '<div />' } }
  ] })
  await router.push('/community')
  const card={
    challenge:{id:1,title:'每天读几页',topic:'一起阅读',description:'读一本书',badge:'书页收藏家',goal:21,minutes:20},
    entries:[] as {day:string;note:string;source:string}[],participants:0,joined:'',state:'none',
    completed:[],scheduled:[],planId:-10001,items:[{title:'每天读几页',day:1,time:'20:00',minutes:20,level:2}]
  }
  const request = vi.fn(async (url: string, options?: RequestInit): Promise<unknown> => {
    if(url==='/community/folders')return options?.method==='POST'?42:[{id:0,name:'未分类',count:0},{id:17,name:'学习资料',count:1}]
    if(url.startsWith('/community/folders/')||url.startsWith('/community/posts/5/folder/'))return true
    if(url==='/community/messages/unread')return 1
    if(url==='/community/messages')return [{profileId:33,name:'读者',preview:'一起复习吗',unread:true,mine:false}]
    if(url==='/community/messages/33')return options?.method==='POST'?true:{name:'读者',items:[{id:75,text:'一起复习吗',mine:false,time:new Date().toISOString()}],more:false}
    if(url==='/community/messages/33?after=75')return {name:'读者',items:[{id:76,text:'明天见',mine:true,time:new Date().toISOString()}],more:false}
    if(url.startsWith('/community/messages/33/'))return true
    if(url.startsWith('/community/recruitments?')){
      const manage=url.includes('view=manage')
      const mine=url.includes('view=mine')
      return {teams:[{name:'设计团队',id:12,recruiting:false}],more:false,items:[{
        id:9,teamName:'设计团队',teamId:manage?12:null,title:'寻找搭档',description:'共同学习',capacity:2,admitted:1,accepting:true,manager:manage,
        state:mine?'pending':null,message:mine?'想参与设计':null,applications:manage?[{id:88,nickname:'读者',state:'pending',message:'想参与设计',createdAt:new Date().toISOString()}]:[]
      }]}
    }
    if(url.startsWith('/community/recruitments'))return true
    if(url.startsWith('/community/posts/5/reactions/'))return true
    if(url==='/community/interactions/unread')return 1
    if(url==='/community/interactions/read'||url==='/notifications/91/read')return true
    if(url.startsWith('/community/interactions?'))return {size:15,total:1,list:[
      {id:91,relatedType:'community_follow',relatedId:33,title:'读者 关注了你',content:'查看对方的社区主页',createdAt:new Date().toISOString(),isRead:false}
    ]}
    if(url==='/community/profile'||url==='/community/profiles/33')return {
      id:33,name:'读者',mine:url==='/community/profile',bio:'',likes:12,saves:5,posts:2,plans:1,following:0,followers:1,
      showChallenges:options?.method==='PUT',milestones:[{id:7,title:'今天先做一件事',days:1,goal:1,badge:'行动第一步'}]
    }
    if (url==='/community/challenges') return {today:'2026-12-29',timezone:'Asia/Shanghai',challenges:[JSON.parse(JSON.stringify(card))]}
    if (url.endsWith('/membership?action=join')) {card.state='active';card.joined='2026-12-29';return true}
    if (url.endsWith('/checkins')) {
      const {day,note}=JSON.parse(String(options?.body))
      card.entries=[{day,note,source:'manual'}]
      return true
    }
    if (url==='/community/examples') return [{id:-1,title:'三天自习',category:'学习备考',content:'学以致用',items:[
      {title:'复习',day:1,time:'09:30',minutes:25,level:2},{title:'总结',day:1,time:'10:00',minutes:15,level:1},
      {title:'回顾',day:3,time:'10:00',minutes:15,level:1}
    ]}]
    if (url==='/community/topics') return [{name:'自习',count:1}]
    if (url==='/community/profiles/33/follow?active=true') return true
    if (url.startsWith('/community/schedule-candidates?')) return [
      {privateLabel:'内部会议号码123',day:1,time:'10:00',minutes:30,level:3,description:'私人内容'}
    ]
    if (url==='/community/posts'&&options?.method==='POST') return 8
    if (url==='/home/today') return {fatigue:{trackingEnabled:true,completedCount:3,pendingCount:2,dynamicScore:80}}
    if (url.endsWith('/settings')) return { enabled: true }
    if (url.endsWith('/preview')) return { dates: ['2027-02-01'], timezone: 'Asia/Shanghai', scores: [], conflicts: ['时间重叠'], conflictVersion: 'old' }
    if (importSucceeds && url.endsWith('/import'))return [42]
    if (importSucceeds && url.endsWith('/imports'))return [{date:'2027-02-01',count:1,post:5,canUndo:true}]
    if (importSucceeds && url.startsWith('/community/imports/5?start='))return 1
    if (url.endsWith('/import')) throw new Error('时间冲突已变化，请重新预览')
    if (url === '/community/appeals?page=1') return { items: [{ id: 4, kind: 'post', state: 'open', summary: '测试计划' }], more: false }
    if (url === '/community/appeals/4' && options?.method === 'POST') return true
    if (url.endsWith('/imports')) return []
    if (url.endsWith('/reports')) return true
    if (url.startsWith('/community/posts?')) return { items: [{
      id: 5, title: '阅读计划', author: '读者', content: '每天阅读', createdAt: new Date().toISOString(),
      items: [{ day: 1, time: '12:15', minutes: 25, level: 2, title: '阅读' }], ...postFields
    }], more: false }
    throw new Error('unexpected request ' + url)
  })
  const client = { loggedIn: true, profile: { id: 15 }, request, loadProfile: vi.fn(), schedulesPath: '/schedule' }
  const wrapper = mount(MobileCommunity, { global: {
    plugins: [createPinia(), router], provide: { [communityClientKey as symbol]: client },
  } })
  await flushPromises()
  async function click(label: string) {
    const button = wrapper.findAll('button').find(b => b.text().includes(label))
    if (!button) throw Error('找不到按钮 ' + label + ' ' + wrapper.text())
    await button.trigger('click')
    await flushPromises()
  }
  return { wrapper, click, request, client }
}

it('我的帖子显示配图审核状态和修改入口', async () => {
  const pending = await screen({ mine: true, imageState: 'pending' })
  expect(pending.wrapper.text()).toContain('配图审核中')
  pending.wrapper.unmount()
  const { wrapper, click } = await screen({ mine: true, imageState: 'rejected', imageNote: '请遮盖个人信息' })
  expect(wrapper.text()).toContain('请遮盖个人信息')
  await click('编辑并替换配图')
  expect(wrapper.text()).toContain('编辑帖子')
  wrapper.unmount()
})

it('举报帖子时带上浏览时的版本', async () => {
  const { wrapper, click, request } = await screen({ revision: 8 })
  await click('举报 / 屏蔽')
  await wrapper.get('textarea[aria-label="举报原因"]').setValue('配图与正文无关')
  await click('提交举报')
  const body = request.mock.calls.find(([url]) => url.endsWith('/reports'))?.[1]?.body
  expect(JSON.parse(String(body))).toEqual({ revision: 8, reason: '配图与正文无关' })
  wrapper.unmount()
})

it('移动端使用独立认证接口，草稿按账号恢复，记录入口可以返回列表', async () => {
  const { wrapper, click } = await screen()
  expect(wrapper.text()).toContain('阅读计划')
  await click('发布到社区')
  await wrapper.get('input[aria-label="标题"]').setValue('一份草稿')
  await click('返回列表')
  await click('继续本机草稿')
  expect((wrapper.get('input[aria-label="标题"]').element as HTMLInputElement).value).toBe('一份草稿')
  await click('舍弃草稿')
  await click('导入记录')
  expect(wrapper.text()).toContain('暂无记录')
  await click('最新动态')
  expect(wrapper.text()).toContain('阅读计划')
  wrapper.unmount()
})

it('发生冲突时需主动勾选，改动时间自动清除旧预览', async () => {
  const { wrapper, click, request } = await screen()
  await click('查看与使用')
  await wrapper.get('form.plan-block').trigger('submit')
  await flushPromises()
  expect(wrapper.text()).toContain('有时间冲突')
  expect(wrapper.get('.plan-block button[type="submit"]').attributes('disabled')).toBeDefined()
  await wrapper.get('.conflicts input').setValue(true)
  expect(wrapper.get('.plan-block button[type="submit"]').attributes('disabled')).toBeUndefined()
  await wrapper.get('input[type="time"]').setValue('14:00')
  expect(wrapper.text()).not.toContain('有时间冲突')
  expect(request.mock.calls.some(([url]) => url.endsWith('/import'))).toBe(false)
  wrapper.unmount()
})

it('已确认的冲突变化后要求重新预览并取消勾选', async () => {
  const { wrapper, click, request } = await screen()
  await click('查看与使用')
  const form = wrapper.get('form.plan-block')
  await form.trigger('submit')
  await flushPromises()
  await wrapper.get('.conflicts input').setValue(true)
  await form.trigger('submit')
  await flushPromises()
  const body = request.mock.calls.find(([url]) => url.endsWith('/import'))?.[1]?.body
  expect(JSON.parse(String(body)).acceptedConflicts).toBe('old')
  expect(wrapper.text()).toContain('请重新预览')
  expect(wrapper.find('.conflicts').exists()).toBe(false)
  await form.trigger('submit')
  await flushPromises()
  expect((wrapper.get('.conflicts input').element as HTMLInputElement).checked).toBe(false)
  wrapper.unmount()
})

it('我的申诉提交说明后显示复核中且不能重复提交', async () => {
  const { wrapper, click, request } = await screen()
  await click('我的申诉')
  expect(wrapper.text()).toContain('测试计划')
  await wrapper.get('textarea').setValue('  请核实  ')
  await wrapper.get('article form').trigger('submit')
  await flushPromises()
  expect(request).toHaveBeenCalledWith('/community/appeals/4', { method: 'POST', body: JSON.stringify({ reason: '请核实' }) })
  expect(wrapper.text()).toContain('等待复核')
  expect(wrapper.find('article form').exists()).toBe(false)
  wrapper.unmount()
})

it('按日期时间预览，展开后保留原始导入顺序', async () => {
  const items = ['18:00','09:00','10:00','11:00'].map((time,i) => ({
    time, day:1, minutes:15, title:'读书'+i, level:2,
  }))
  const {wrapper,click,request} = await screen({items})
  expect(wrapper.findAll('.preview-list time').map(t => t.text())).toEqual(['第1天 09:00','第1天 10:00','第1天 11:00'])
  await click('展开其余')
  expect(wrapper.findAll('.preview-list li')).toHaveLength(4)
  await click('查看与使用')
  await wrapper.get('form.plan-block').trigger('submit')
  await flushPromises()
  const body = request.mock.calls.find(([url]) => url.endsWith('/preview'))?.[1]?.body
  expect(JSON.parse(String(body)).selected[0]).toMatchObject({index:0,time:'18:00'})
  wrapper.unmount()
})

it('按话题浏览并关注公开主页，不提交内部账号编号',async()=>{
  const {wrapper,click,request}=await screen({profileId:33,following:false})
  await click('自习')
  expect(request.mock.calls.some(([url])=>new URL(url,'http://localhost').searchParams.get('topic')==='自习')).toBe(true)
  await click('＋ 关注')
  expect(request).toHaveBeenCalledWith('/community/profiles/33/follow?active=true',{method:'PUT'})
  expect(wrapper.text()).toContain('已关注')
  wrapper.unmount()
})

it('日程快照在用户确认前不发布，草稿和请求均不含私人字段',async()=>{
  const {wrapper,click,request}=await screen()
  await click('分享日程')
  await wrapper.get('.choices input').setValue(true)
  await click('加入草稿')
  expect(wrapper.text()).not.toContain('内部会议号码')
  await wrapper.get('input[aria-label="标题"]').setValue('早晨读书')
  await wrapper.get('select[aria-label="分类"]').setValue('学习备考')
  await wrapper.get('input[aria-label="话题"]').setValue('#读书 #学习')
  await wrapper.get('textarea[aria-label="正文"]').setValue('每天坚持')
  await wrapper.get('.item-title').setValue('公开安排')
  expect(localStorage.getItem('dayliane.community.draft.v1.15')).not.toContain('内部会议号码')
  await wrapper.get('.composer').trigger('submit')
  await flushPromises()
  expect(wrapper.text()).toContain('发布预览')
  expect(request.mock.calls.some(([url])=>url==='/community/posts')).toBe(false)
  await wrapper.get('.composer').trigger('submit')
  await flushPromises()
  const call=request.mock.calls.find(([url])=>url==='/community/posts')
  const data=JSON.parse(String(call?.[1]?.body))
  expect(data.items).toEqual([{title:'公开安排',time:'10:00',minutes:30,level:3,day:1}])
  expect(data.topics).toEqual(['读书','学习'])
  expect(localStorage.getItem('dayliane.community.draft.v1.15')).toBeNull()
  wrapper.unmount()
})

it('复盘只写入经用户选择的完成统计',async()=>{
  const {wrapper,click}=await screen()
  await click('发布到社区')
  await click('复盘')
  await click('填入今日汇总')
  expect((wrapper.get('textarea').element as HTMLTextAreaElement).value).toBe('今天完成了 3 项个人工作，还有 2 项待处理。')
  wrapper.unmount()
})

it('示例库能单独预览和精简计划，不把模板当成用户帖子发布',async()=>{
  const {wrapper,click,request}=await screen()
  await click('计划库')
  await click('三天自习')
  await click('每天只选首项')
  const form=wrapper.get('.examples form')
  await form.trigger('submit')
  await flushPromises()
  const call=request.mock.calls.find(([url])=>url==='/community/posts/-1/preview')
  expect(JSON.parse(String(call?.[1]?.body)).selected.map((item:{index:number})=>item.index)).toEqual([0,2])
  expect(wrapper.text()).toContain('有时间冲突')
  await click('恢复原计划')
  expect(wrapper.text()).not.toContain('有时间冲突')
  expect(wrapper.text()).toContain('已选 3 项')
  expect(request.mock.calls.some(([url])=>url.endsWith('/import'))).toBe(false)
  wrapper.unmount()
})

it('加入和打卡不会直接创建日程或发帖，分享草稿排除私人心得',async()=>{
  const {wrapper,click,request}=await screen()
  await click('挑战中心')
  await click('每天读几页')
  await click('加入挑战')
  await wrapper.get('.journey textarea').setValue('私密的阅读想法')
  await wrapper.get('.journey form').trigger('submit')
  await flushPromises()
  expect(wrapper.text()).toContain('今天已打卡')
  expect(wrapper.text()).toContain('私密的阅读想法')
  expect(wrapper.findAll('.steps .filled')).toHaveLength(1)
  await click('分享进度到社区')
  const draft=JSON.parse(localStorage.getItem('dayliane.community.draft.v1.15')||'{}')
  expect(draft.kind).toBe('打卡')
  expect(draft.content).toContain('1 / 21')
  expect(JSON.stringify(draft)).not.toContain('私密')
  expect(request.mock.calls.some(([url])=>url==='/community/posts'||url.endsWith('/import'))).toBe(false)
  wrapper.unmount()
})

it('分享挑战进度时保留原有社区草稿',async()=>{
  const key='dayliane.community.draft.v1.15'
  const before=JSON.stringify({title:'之前的文字',items:[]})
  localStorage.setItem(key,before)
  const {wrapper,click}=await screen()
  await click('挑战中心')
  await click('每天读几页')
  await click('加入挑战')
  await wrapper.get('.journey form').trigger('submit')
  await flushPromises()
  await click('分享进度到社区')
  expect(wrapper.text()).toContain('已有未发布的社区草稿')
  expect(localStorage.getItem(key)).toBe(before)
  wrapper.unmount()
})

it('主页展示统计和已获徽章，修改公开范围需要保存', async()=>{
  const {wrapper,click,request}=await screen({likes:0,liked:false,saved:false})
  await click('我的主页')
  expect(wrapper.find('.profile-numbers').text()).toContain('12获赞5被收藏')
  expect(wrapper.find('.milestones').text()).toContain('行动第一步')
  expect(wrapper.find('.milestones').text()).toContain('仅自己可见')
  await click('编辑主页')
  await wrapper.get('.share-progress input').setValue(true)
  await wrapper.get('.profile-box form').trigger('submit')
  await flushPromises()
  expect(request).toHaveBeenCalledWith('/community/profile',{method:'PUT',body:JSON.stringify({bio:'',showChallenges:true})})
  expect(wrapper.find('.milestones').text()).toContain('已公开')
  await wrapper.get('.actions button:first-child').trigger('click')
  await flushPromises()
  await wrapper.get('.actions button:nth-child(2)').trigger('click')
  await flushPromises()
  expect(wrapper.find('.profile-numbers').text()).toContain('13获赞6被收藏')
  wrapper.unmount()
})

it('互动消息可筛选关注，标记已读后打开对应主页',async()=>{
  const {wrapper,click,request}=await screen()
  expect(wrapper.find('.inbox-entry').text()).toContain('1')
  await click('互动消息')
  await click('关注')
  expect(request.mock.calls.some(([url])=>url==='/community/interactions?filter=follows&page=1')).toBe(true)
  await click('读者 关注了你')
  expect(request).toHaveBeenCalledWith('/notifications/91/read',{method:'PUT'})
  expect(wrapper.find('.profile-box').text()).toContain('读者')
  expect(wrapper.find('.profile-box').text()).not.toContain('编辑主页')
})

it('社区全部已读不会调用全站已读',async()=>{
  const {click,request}=await screen()
  await click('互动消息')
  await click('全部已读')
  expect(request).toHaveBeenCalledWith('/community/interactions/read',{method:'PUT'})
  expect(request.mock.calls.some(([url])=>url==='/notifications/read-all')).toBe(false)
})

it('招募列表填写申请后可查看并撤回',async()=>{
  const {wrapper,click,request}=await screen()
  await click('团队招募')
  expect(wrapper.find('.listing').text()).toContain('剩余 1 个名额')
  await click('申请加入')
  await wrapper.get('.recruit-form textarea').setValue('想参与设计')
  await wrapper.get('.recruit-form').trigger('submit')
  await flushPromises()
  expect(request).toHaveBeenCalledWith('/community/recruitments/9/applications',{method:'POST',body:JSON.stringify({message:'想参与设计'})})
  expect(wrapper.find('.listing').text()).toContain('待审批')
  await click('撤回申请')
  await click('确认撤回')
  expect(request).toHaveBeenCalledWith('/community/recruitments/9/applications/me',{method:'DELETE',body:undefined})
  wrapper.unmount()
})

it('发布招募使用已有团队，通过申请需要二次确认',async()=>{
  const {wrapper,click,request}=await screen()
  await click('团队招募')
  await click('发布招募')
  await wrapper.get('.recruit-form input[maxlength]').setValue('寻找搭档')
  await wrapper.get('.recruit-form textarea').setValue('共同学习')
  await wrapper.get('.recruit-form').trigger('submit')
  await flushPromises()
  const body=request.mock.calls.find(([url])=>url==='/community/recruitments')?.[1]?.body
  expect(JSON.parse(String(body))).toEqual({teamId:12,title:'寻找搭档',description:'共同学习',capacity:3})
  await click('通过申请')
  expect(wrapper.find('.decision').text()).toContain('最后一个名额')
  expect(request.mock.calls.some(([url])=>url.includes('decision='))).toBe(false)
  await click('确认通过')
  expect(request).toHaveBeenCalledWith('/community/recruitments/9/applications/88?decision=approve',{method:'PUT',body:undefined})
  wrapper.unmount()
})

it('新建收藏夹并移入当前收藏，按分类浏览及删除时不取消收藏',async()=>{
  const {wrapper,click,request}=await screen({saved:true,folderId:17})
  await click('移动到收藏夹')
  await click('新建收藏夹')
  await wrapper.get('.folder-panel input').setValue('我的阅读')
  await wrapper.get('.folder-panel form').trigger('submit')
  await flushPromises()
  expect(request).toHaveBeenCalledWith('/community/posts/5/folder/42',{method:'PUT'})
  await click('我的收藏')
  await click('学习资料')
  expect(request.mock.calls.some(([url])=>url.includes('view=saved')&&url.includes('folder=17'))).toBe(true)
  await click('删除收藏夹')
  expect(wrapper.find('.folder-panel').text()).toContain('不会取消收藏')
  await wrapper.get('.folder-panel form').trigger('submit')
  await flushPromises()
  expect(request).toHaveBeenCalledWith('/community/folders/17',{method:'DELETE'})
  expect(request.mock.calls.some(([url])=>url.includes('/reactions/save'))).toBe(false)
  wrapper.unmount()
})

it('打开私信会话、发送和屏蔽时使用社区主页编号',async()=>{
  const {wrapper,click,request}=await screen()
  await click('我的私信')
  await click('一起复习吗')
  expect(request).toHaveBeenCalledWith('/community/messages/33/read?through=75',{method:'PUT'})
  await wrapper.get('.thread textarea').setValue('明天见')
  await wrapper.get('.thread form').trigger('submit')
  await flushPromises()
  expect(request).toHaveBeenCalledWith('/community/messages/33',{method:'POST',body:JSON.stringify({text:'明天见'})})
  expect(wrapper.get('.outgoing').text()).toContain('明天见')
  await click('屏蔽')
  await click('确认屏蔽')
  expect(request).toHaveBeenCalledWith('/community/messages/33/block',{method:'PUT'})
  wrapper.unmount()
})

it('移动端成功导入和撤销后保留确认提示，不重新加载账号资料', async()=>{
  const {wrapper,click,client}=await screen({},true)
  await click('查看与使用')
  await wrapper.get('form.plan-block').trigger('submit')
  await flushPromises()
  await wrapper.get('.conflicts input').setValue(true)
  await wrapper.get('form.plan-block').trigger('submit')
  await flushPromises()
  expect(wrapper.text()).toContain('已将 1 项加入「社区计划」分组')
  expect(wrapper.get('.plan-block a').attributes('href')).toContain('/schedule')
  await click('导入记录')
  await click('撤销导入')
  await click('确认撤销')
  expect(wrapper.text()).toContain('已撤销 1 项个人日程')
  expect(client.loadProfile).toHaveBeenCalledTimes(1)
  wrapper.unmount()
})
