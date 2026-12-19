// Offline distributions: markdown-it 14.1.1, KaTeX 0.16.27, Mermaid 11.12.2.
const md = markdownit({html:false, breaks:true})
const escapeHtml = md.utils.escapeHtml
const fence = md.renderer.rules.fence
md.renderer.rules.fence = (tokens,i,...args) =>
    tokens[i].info.trim() === 'mermaid'
        ? '<div class="diagram">'+escapeHtml(tokens[i].content)+'</div>'
        : fence(tokens,i,...args)
md.renderer.rules.image = (tokens,i) => {
    const src = tokens[i].attrGet('src')
    if (!/^photos\/[a-f0-9-]{36}\.jpg$/.test(src)) return escapeHtml(tokens[i].content)
    return '<img alt="Ảnh ghi chú" src="'+src+'">'
}
md.inline.ruler.before('escape','math',(state,silent)=>{
    if(!state.src.startsWith('$$',state.pos)) return false
    const end = state.src.indexOf('$$',state.pos+2)
    if(end<0) return false
    if(!silent) state.push('math','',0).content = state.src.slice(state.pos+2,end)
    state.pos=end+2
    return true
})
md.renderer.rules.math = (tokens,i) => katex.renderToString(tokens[i].content,{
    throwOnError:false,trust:false,maxSize:20,displayMode:tokens[i].content.includes('\n')
})
function loadMermaid(){
    return new Promise((resolve,reject)=>{
        const script=document.createElement('script')
        script.src='mermaid.min.js'
        script.onload=resolve
        script.onerror=reject
        document.head.append(script)
    })
}
async function renderNote(title,source){
    const main=document.querySelector('main')
    main.innerHTML=(title ? '<h1 class="print-title">'+escapeHtml(title)+'</h1>' : '')+md.render(source)
    for(const item of main.querySelectorAll('li,li > p:first-child')){
        const text=item.firstChild
        if(text?.nodeType===Node.TEXT_NODE)
            text.data=text.data.replace(/^\[([ xX])\] /,(_,mark)=>mark===' '?'☐ ':'☑ ')
    }
    for(const link of main.querySelectorAll('a[href^="audio/"]')){
        const src=link.getAttribute('href')
        if(!/^audio\/[a-f0-9-]{36}\.m4a$/.test(src)) continue
        const box=document.createElement('div')
        box.className='audio'
        box.append(link.textContent)
        const player=box.appendChild(document.createElement('audio'))
        player.controls=true
        player.preload='metadata'
        player.src=src
        player.onerror=()=>box.replaceChildren(link.textContent+' (không có trên thiết bị này)')
        link.replaceWith(box)
    }
    const diagrams=main.querySelectorAll('.diagram')
    if(diagrams.length){
        await loadMermaid()
        mermaid.initialize({startOnLoad:false,securityLevel:'strict',suppressErrorRendering:true,
            theme:'default',flowchart:{htmlLabels:false},fontFamily:'sans-serif'})
        let i=0
        for(const box of diagrams){
            const code=box.textContent.trim()
            try{
                if(code.startsWith('---') || code.includes('%%{')) throw Error()
                const result=await mermaid.render('diagram'+(++i),code)
                box.innerHTML=result.svg
            }catch{
                box.classList.add('error')
                box.textContent='Kiểm tra lại cú pháp Mermaid'
                box.appendChild(document.createElement('pre')).textContent=code
            }
        }
    }
    await Promise.all(Array.from(main.querySelectorAll('img'),async img=>{
        try{await img.decode()}catch{
            img.replaceWith('Ảnh không có trên thiết bị này')
        }
    }))
    await document.fonts.ready
    document.title='ready'
}
