(() => {
    const original=window.fetch;
    if (!original || window.studyRequestStatus) return;
    window.studyRequestStatus=true;
    function remember(id,url) {
        try {
            if (id && /^[0-9a-f-]{36}$/i.test(id) && new URL(url).origin===location.origin)
                sessionStorage.setItem('study.lastFailure',JSON.stringify({id,at:Date.now()}));
        } catch { /* Ignore blocked storage. */ }
    }
    window.fetch=async function(...args) {
        const response=await original.apply(window,args);
        if(response.status>=400) remember(response.headers.get('X-Study-Request'),response.url);
        return response;
    };
    const send=XMLHttpRequest.prototype.send;
    XMLHttpRequest.prototype.send=function(...args) {
        this.addEventListener('load',()=>{
            if(this.status>=400) remember(this.getResponseHeader('X-Study-Request'),this.responseURL);
        },{once:true});
        return send.apply(this,args);
    };
    async function notice(){
        const host=document.getElementById('study-maintenance');
        if(!host || document.hidden) return;
        try {
            const response=await original('/api/studio/maintenance',{cache:'no-store'});
            if(!response.ok) return;
            const data=await response.json();
            host.hidden=!data.end;
            if(data.end) host.textContent=(data.active?'점검 중 · ':'점검 예정 · ')+data.message+' · '+
                data.start.slice(0,16).replace('T',' ')+' ~ '+data.end.slice(0,16).replace('T',' ')+' (한국 시간)';
        } catch { /* The next refresh retries automatically. */ }
    }
    document.addEventListener('DOMContentLoaded',()=>{notice();setInterval(notice,60000);});
})();
