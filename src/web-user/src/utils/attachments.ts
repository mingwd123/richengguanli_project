export const formats = ['jpg','jpeg','png','webp','pdf','doc','docx','xls','xlsx','ppt','pptx','txt','md','csv']
export function fileSize(bytes: number) {
  return bytes >= 1048576 ? (bytes / 1048576).toFixed(1) + ' MB' : Math.ceil(bytes / 1024) + ' KB'
}
export function fileError(file: File, current: {name:string;size:number;lastModified?:number}[]) {
  if (current.length >= 5) return '最多添加 5 个附件'
  if (!file.name.includes('.') || !formats.includes(file.name.split('.').pop()!.toLowerCase())) return '不支持此格式'
  if (!file.size || file.size > 5 * 1048576) return '文件不能为空，单个文件最大 5 MB'
  if (file.name.length > 200) return '文件名不能超过 200 个字符'
  if (current.some(f => f.name === file.name && f.size === file.size && f.lastModified === file.lastModified)) return '已添加相同文件'
  if (current.reduce((sum,f) => sum + f.size, file.size) > 10 * 1048576) return '附件总大小不能超过 10 MB'
  return ''
}
