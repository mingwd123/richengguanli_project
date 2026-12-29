import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { execution, legacyExecution, merged, resumeExecution, type Request, type Sheet, type Snapshot } from './execution'

const sheet=(version=0,notes=''):Sheet=>({version,notes,steps:[]})
const snapshot=(version=0,notes='',conflict=false):Snapshot=>({sheet:sheet(version,notes),rounds:[],conflict})
const target={kind:'schedule' as const,id:7}
const saved=new Map<string,string>()
const storage={
  getItem:(k:string)=>saved.get(k)||null,
  setItem:(k:string,v:string)=>saved.set(k,v),
  removeItem:(k:string)=>saved.delete(k),
  get length(){return saved.size},
  key:(i:number)=>[...saved.keys()][i]
}

describe('private execution records',()=>{
  beforeEach(()=>{saved.clear();vi.stubGlobal('localStorage',storage)})
  afterEach(()=>vi.unstubAllGlobals())

  it('keeps newer keystrokes while an older revision is saving',async()=>{
    const send=vi.fn().mockResolvedValueOnce(snapshot(1,'first')).mockResolvedValueOnce(snapshot(2,'second'))
    const e=execution(41,target,send as Request)
    e.edit(sheet(0,'first'))
    const job=e.sync()
    e.edit(sheet(0,'second'))
    await job
    expect(JSON.parse(send.mock.calls[1][1].body)).toEqual(sheet(1,'second'))
    expect(e.data.sheet).toEqual(sheet(2,'second'))
    expect(e.data.dirty).toBe(false)
  })

  it('retains both copies until a conflict is explicitly resolved',async()=>{
    const send=vi.fn().mockResolvedValueOnce(snapshot(2,'remote',true)).mockResolvedValueOnce(snapshot(3,'remote\n\nmine'))
    const e=execution(42,target,send as Request)
    e.edit(sheet(1,'mine'))
    await e.sync()
    expect(e.data.remote?.notes).toBe('remote')
    expect(e.data.sheet.notes).toBe('mine')
    e.resolve('merge')
    await Promise.resolve()
    expect(e.data.backup?.notes).toBe('remote')
    expect(e.data.sheet).toEqual(sheet(3,'remote\n\nmine'))
  })

  it('merges note-only changes with a check or deletion on another device',()=>{
    const base={...sheet(1,'old'),steps:[{label:'准备',done:false}]}
    const local={...base,notes:'new'}
    const remote={...sheet(2,'old'),steps:[{label:'准备',done:true}]}
    expect(merged(local,remote,base)).toEqual({...remote,notes:'new'})
    expect(merged(sheet(1,'old'),{...local,version:2},base)).toEqual(sheet(2,'new'))
  })

  it('preserves differing check states and intentional duplicates',()=>{
    const step={label:'核对',done:true}
    expect(merged({...sheet(),steps:[step,step]},{...sheet(3),steps:[step,{...step,done:false}]}).steps)
      .toEqual([step,{...step,done:false},step])
  })

  it('persists offline edits, retries only for the active account and drops deleted entries',async()=>{
    const send=vi.fn().mockRejectedValueOnce(new Error('offline')).mockResolvedValueOnce(snapshot(1,'mine'))
      .mockRejectedValueOnce({code:404,message:'日程不存在或不可访问'})
    const e=execution(43,target,send as Request)
    e.edit(sheet(0,'mine'))
    await e.sync()
    expect(JSON.parse([...saved.values()][0]).dirty).toBe(true)
    resumeExecution(44,send as Request)
    expect(send).toHaveBeenCalledTimes(1)
    resumeExecution(43,send as Request)
    await Promise.resolve()
    expect(send.mock.calls[1][0]).toBe('/execution/43/schedule/7')
    expect(e.data.dirty).toBe(false)
    await e.sync()
    expect(saved.size).toBe(0)
    expect(e.status.removed).toBe(true)
  })

  it('does not upload legacy data without confirmation or count interrupted rounds',async()=>{
    const row={target,actualMinutes:25,startedAt:'2026-01-01T03:20:00Z',finished:true}
    storage.setItem('dayliane_desktop_focus_records:45',JSON.stringify([row,{...row,finished:false}]))
    storage.setItem('dayliane.execution.45.schedule.7',JSON.stringify(sheet(0,'private')))
    const send=vi.fn().mockResolvedValue(snapshot())
    const e=execution(45,target,send as Request)
    await e.sync()
    expect(e.data.sheet.notes).toBe('')
    expect(send.mock.calls[0][1]).toBeUndefined()
    expect(legacyExecution(46,target)?.sheet.notes).toBe('')
    const old=legacyExecution(45,target)!
    expect(old.sheet.notes).toBe('private')
    expect(old.rounds).toHaveLength(1)
    send.mockResolvedValue({...snapshot(),rounds:old.rounds})
    e.enqueue([...old.rounds,...old.rounds])
    await Promise.resolve()
    expect(JSON.parse(send.mock.calls[1][1].body)).toEqual(old.rounds)
    expect(e.data.queue).toHaveLength(0)
  })
})
