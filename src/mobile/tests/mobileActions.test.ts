// @vitest-environment jsdom
import { describe,expect,it,vi } from 'vitest'
import { flushPromises,mount } from '@vue/test-utils'
import { nextTick } from 'vue'
import PullRefresh from '@/components/PullRefresh.vue'
import SwipeEntry from '@/components/SwipeEntry.vue'
import ScheduleFiles from '@/components/ScheduleFiles.vue'
const request=vi.hoisted(()=>vi.fn())
vi.mock('@/stores/auth',()=>({useAuthStore:()=>({authedRequest:request})}))

describe('日程卡片操作',()=>{
  it('左滑只显示操作，再点击才触发延期',async()=>{
    const w=mount(SwipeEntry,{props:{pending:true,title:'测试',locked:false}})
    const el=w.find('.front')
    const point={isPrimary:true,pointerId:1,button:0,clientY:40}
    await el.trigger('pointerdown',{...point,clientX:160})
    await el.trigger('pointermove',{...point,clientX:45})
    await el.trigger('pointerup',{...point,clientX:45})
    expect(w.emitted('remove')).toBeUndefined()
    expect(w.find('.end').text()).toContain('延期')
    await w.find('.end button').trigger('click')
    expect(w.emitted('defer')).toHaveLength(1)
    w.unmount()
  })
  it('专注进度日程右滑给出进度入口，纵向拖动不触发',async()=>{
    const w=mount(SwipeEntry,{props:{pending:true,progress:true,title:'项目',locked:false}})
    const el=w.find('.front')
    const point={isPrimary:true,pointerId:1,button:0,clientX:40,clientY:40}
    for(const y of [200,40]){
      await el.trigger('pointerdown',point)
      await el.trigger('pointermove',{...point,clientX:130,clientY:y})
      await el.trigger('pointerup',point)
      expect(w.find('.start').exists()).toBe(y===40)
    }
    expect(w.find('.start').text()).toBe('进度')
    w.unmount()
  })
  it('仅在顶部超过阈值才下拉刷新，刷新时不重复请求',async()=>{
    const host=document.createElement('main')
    host.className='shell-content'
    document.body.appendChild(host)
    const refresh=vi.fn(async()=>{})
    const w=mount(PullRefresh,{attachTo:host,props:{refresh}})
    function pull(y:number){
      for(const [type,clientY] of [['touchstart',0],['touchmove',y],['touchend',y]] as const){
        host.dispatchEvent(Object.assign(new Event(type,{cancelable:true}),{touches:[{clientX:20,clientY}]}))
      }
    }
    host.scrollTop=15;pull(140)
    host.scrollTop=0;pull(35)
    expect(refresh).not.toHaveBeenCalled()
    pull(140);pull(140)
    expect(refresh).toHaveBeenCalledTimes(1)
    await nextTick()
    w.unmount();host.remove()
  })
  it('已有附件参与总数限制，上传失败支持单文件重试',async()=>{
    const list=Array.from({length:4},(_,id)=>({id,size:800,mime:'text/plain',name:id+'.txt'}))
    request.mockResolvedValueOnce(list).mockRejectedValueOnce(new Error('网络中断')).mockResolvedValueOnce([...list,{id:8,name:'ok.txt',mime:'text/plain',size:1}])
    const w=mount(ScheduleFiles,{props:{id:11}})
    await flushPromises()
    const field=w.findAll('input')[2]
    Object.defineProperty(field.element,'files',{value:[new File(['a'],'ok.txt'),new File(['b'],'extra.txt')]})
    await field.trigger('change')
    await flushPromises()
    expect(w.text()).toContain('最多添加 5 个附件')
    expect(w.text()).toContain('网络中断')
    await w.findAll('button').find(b=>b.text()==='重试')!.trigger('click')
    await flushPromises()
    expect(w.text()).not.toContain('未上传')
    expect(request).toHaveBeenCalledTimes(3)
    expect(request.mock.calls[2][0]).toBe('/schedules/11/attachments')
    w.unmount()
  })
})
