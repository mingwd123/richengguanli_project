import {computed,ref,type Ref} from 'vue'
import {useAppStore} from '@web/stores/app'
import {companionPose} from '@web/utils/companion'
import {planDay} from '../utils/quickDay'

const shared=ref({key:'',ids:[] as number[]})

export function useTodayPlan(date:Ref<string>,now:Ref<number>){
  const store=useAppStore()
  const key=computed(()=>store.profile?.id+'/'+date.value)
  const skipped=computed({
    get:()=>shared.value.key===key.value?shared.value.ids:[],
    set:(ids:number[])=>{shared.value={key:key.value,ids}}
  })
  const daily=computed(()=>store.fatigueDaily?.localDate===date.value?store.fatigueDaily:null)
  const tracking=computed(()=>store.fatigueProfile?.fatigueTrackingEnabled && store.fatigueProfile.featureEnabled &&
    daily.value?.trackingEnabled!==false && daily.value?.featureEnabled!==false)
  const score=computed(()=>tracking.value ? daily.value?.dynamic?.rating ?? daily.value?.survey?.score ??
    (store.fatigueSurveyToday?.localDate===date.value ? store.fatigueSurveyToday.survey?.score : null) ?? null : null)
  const pose=computed(()=>companionPose(tracking.value ? daily.value?.dynamicScore ?? score.value : null,tracking.value?daily.value?.predictedScore:undefined))
  const tired=computed(()=>tracking.value && daily.value?.dynamicScore!=null ? daily.value.dynamicScore>=70 : pose.value>=3)
  const ready=computed(()=>store.today.date===date.value)
  const day=computed(()=>planDay(ready.value?store.today.personalSchedules:[],now.value,tired.value,skipped.value))
  const next=computed(()=>day.value.next)
  return {daily,score,tired,pose,skipped,ready,day,next}
}
