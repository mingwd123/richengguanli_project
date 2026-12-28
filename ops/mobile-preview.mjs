import { createServer } from '../src/mobile/node_modules/vite/dist/node/index.js'
import { resolve } from 'node:path'
import { fileURLToPath } from 'node:url'

const root = fileURLToPath(new URL('../src/mobile/', import.meta.url))
process.chdir(root)
const page = `<!doctype html>
<html lang="zh-CN"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>Dayliane · 移动端预览</title>
<style>
*{box-sizing:border-box}body{margin:0;font:14px system-ui,"Microsoft YaHei",sans-serif;color:#203c3a;background:#edf3f3;display:grid;grid-template-rows:auto minmax(0,1fr);height:100dvh}
header{display:flex;align-items:center;justify-content:center;gap:18px;padding:11px 12px;flex-wrap:wrap;background:white;border-bottom:1px solid #dce6e5}
strong{font-size:15px}select{font:inherit;border:1px solid #c7d8d5;color:inherit;border-radius:8px;padding:6px;background:white}
a{color:#08766e;text-decoration:none}main{display:grid;grid-template: minmax(0,1fr)/minmax(0,1fr);place-items:center;overflow:hidden}
#device{flex:none;background:#152429;padding:9px;border-radius:39px;box-shadow:0 18px 45px #11333124;transform-origin:center}
iframe{display:block;border:none;border-radius:30px;background:white}
@media(max-width:520px){header{gap:8px;font-size:12px}strong{display:none}}
</style></head><body>
<header><strong>Dayliane · 移动端预览</strong>
<select aria-label="屏幕尺寸" id="size"><option value="390,844">390 × 844</option><option value="360,800">360 × 800</option><option value="430,932">430 × 932</option><option value="768,1024">768 × 1024</option></select>
<a href="#/" data-target="/">首页</a><a href="#/community" data-target="/community">社区</a><a href="#/mine" data-target="/mine">我的</a></header>
<main><div id="device"><iframe title="Dayliane 移动端" src="/#/"></iframe></div></main>
<script>
const frame=document.querySelector('iframe'), device=document.querySelector('#device'), size=document.querySelector('#size'), main=document.querySelector('main')
function update(){
const [w,h]=size.value.split(',').map(Number)
frame.width=w;frame.height=h
const scale=Math.min(1,(main.clientWidth-24)/(w+18),(main.clientHeight-24)/(h+18))
device.style.transform='scale('+scale+')'
}
document.querySelectorAll('[data-target]').forEach(link=>link.onclick=e=>{e.preventDefault();frame.contentWindow.location.hash=link.dataset.target})
size.onchange=update;window.onresize=update;update()
</script></body></html>`
const server = await createServer({
  root,
  server: { host:'127.0.0.1', port:5175, strictPort:true,
    fs:{allow:[root, resolve(root,'../web-user/src'), resolve(root,'../web-user/node_modules')]} },
  plugins:[{name:'local-phone-preview',configureServer(server){
    server.middlewares.use('/preview.html',(_req,res)=>{
      res.writeHead(200,{'Content-Type':'text/html; charset=UTF-8','Cache-Control':'no-store'})
      res.end(page)
    })
  }}]
})
await server.listen()
server.printUrls()
