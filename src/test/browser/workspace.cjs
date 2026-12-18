// Run against local assets with deterministic HTTP fixtures, without requiring an account.
const {readFileSync, writeFileSync, mkdtempSync, rmSync} = require('node:fs');
const {tmpdir} = require('node:os');
const {join} = require('node:path');
const {pathToFileURL} = require('node:url');
const {spawnSync} = require('node:child_process');
const assert = require('node:assert/strict');

function fixtures() {
    let grants=[], version=1, saved, copy;
    const meeting={id:81, title:'표적 모임', at:'2026-12-24T15:00', notes:'요약 작성', revision:0, replies:[]};
    const room={members:[{id:1,name:'민수'}],tasks:[{id:9,body:'내 배정',assignee:'민수',state:'OPEN'}],pins:[]};
    window.fetch=async (url,options={})=>{
        const body=options.body && JSON.parse(options.body);
        const reply=value=>Response.json(value);
        if(url.startsWith('/api/studio/month/') && url!=='/api/studio/month/2028-02')
            return reply({month:url.slice(-7),entries:[],completed:0,posts:0,diaries:0,minutes:0});
        switch(url) {
            case '/api/memos/csrf':return reply({headerName:'X-XSRF-TOKEN',token:'memo'});
            case '/api/memos':
                if(options.headers['X-XSRF-TOKEN']!=='memo') throw Error('memo token');
                if(copy && copy.creationKey!==body.creationKey) throw Error('duplicate copy');
                copy=body;return reply({id:4});
            case '/api/studio/token':return reply({token:'test'});
            case '/api/organizer':return reply({today:'2028-02-29'});
            case '/api/organizer/calendar/2028-02':return reply([{day:'2028-02-29',kind:'모임',title:'윤일 모임'}]);
            case '/api/studio/month/2028-02':
                return reply({month:'2028-02',entries:[{day:'2028-02-29',kind:'모임',title:'윤일 모임'},
                    {day:'2028-02-01',kind:'할 일',title:'요약 제출'}],completed:0,posts:0,diaries:0,minutes:0});
            case '/api/studio/video-notes':return reply([]);
            case '/api/studio/notes':return reply([{id:3,role:'OWNER',title:'연구',grants}]);
            case '/api/studio/notes/3/share':
                if('content' in body) throw Error('draft leaked');
                grants=body.role==='REMOVE'?[]:[body];return reply({});
            case '/api/studio/notes/3':
                if(!body) return reply({title:'연구',content:version===1?'기존':'서버 수정본',version});
                if(body.version===1) {version++;return new Response('{}',{status:409});}
                saved=body;return reply({version:3});
            case '/api/studio/rooms':return reply([{id:'team',name:'정상 방'}]);
            case '/api/studio/rooms/team':window.opened=true;return reply(room);
            case '/api/studio/rooms/team/meetings?page=0':return reply([]);
            case '/api/studio/rooms/team/meetings/81':return reply(meeting);
            case '/api/organizer/rooms/team':return reply({polls:[]});
            case '/api/studio/rooms/team/tasks':window.assigned=body;return reply({});
            default:return new Response('{}',{status:404});
        }
    };
    const check=(value,why)=>{if(!value)throw Error(why);};
    const click=async text=>{
        const b=Array.from(document.querySelectorAll('button')).find(b=>b.textContent===text);
        check(b,'button '+text);
        await b.onclick({preventDefault(){}});
        await new Promise(done=>setTimeout(done,10));
    };
    window.addEventListener('load',async()=>{
        try {
            await new Promise(done=>setTimeout(done,30));
            if(location.search==='?tab=calendar') {
                check(document.querySelector('[aria-current=date]').dataset.day==='2028-02-29' &&
                    document.getElementById('panel').innerText.includes('윤일 모임'),'organizer selection');
                document.querySelector('[data-day="2028-02-01"]').click();
                check(!document.getElementById('panel').innerText.includes('윤일 모임'),'organizer change');
            } else if(location.hash==='#month') {
                const pick=document.querySelector('input[type=month]');
                pick.value='2028-02';pick.onchange();
                await new Promise(done=>setTimeout(done,20));
                const leap=document.querySelector('[data-day="2028-02-29"]');
                check(leap && document.querySelectorAll('[data-day]').length===29,'leap day');
                leap.click();
                check(leap.getAttribute('aria-pressed')==='true' && document.body.innerText.includes('윤일 모임')
                    && !document.body.innerText.includes('요약 제출'),'filtered day');
                await click('전체');
                check(document.body.innerText.includes('요약 제출'),'unfiltered month');
            } else if(location.hash==='#notes') {
                await click('열기');
                const draft=document.querySelector('dialog textarea');
                draft.value='나의 초안';
                document.querySelector('input[type=email]').value='person@example.test';
                await click('적용');await click('해제');
                check(draft.isConnected && draft.value==='나의 초안' && !saved,'sharing changed draft');
                await click('변경사항 저장');
                check(document.body.innerText.includes('서버 수정본') && draft.value==='나의 초안','conflict');
                await click('새 메모로 보관');
                check(copy.content==='나의 초안' && copy.creationKey && draft.isConnected && !saved,'private copy');
                await click('내 입력을 유지하고 병합');await click('변경사항 저장');
                check(saved.version===2 && saved.content==='나의 초안','retry');
            } else if (location.search.includes('expired')) {
                check(!window.opened && document.body.innerText.includes('참여하고 있지'),'wrong room');
            } else if (location.search.includes('meeting')) {
                check(document.activeElement.innerText.includes('표적 모임') && document.activeElement.matches('.studio-target'),'meeting focus');
                await click('공동 회의록');
                document.querySelector('dialog textarea').select();
                await click('선택한 문장 배정');await click('배정');
                check(window.assigned.body==='요약 작성' && assigned.meetingId===81 && assigned.key,'task selection');
            } else check(document.activeElement.innerText.includes('내 배정') && document.activeElement.matches('.studio-target'),'task focus');
            document.body.textContent='WORKSPACE_OK';
        } catch(error) { document.body.textContent='FAILED '+error.message+' '+document.body.innerText; }
    });
}
const dir=mkdtempSync(join(tmpdir(),'study-browser-'));
try {
    const file=join(dir,'test.html');
    const code=name=>readFileSync('src/main/resources/static/js/studio/'+name+'.js','utf8');
    const organizer=join(dir,'organizer.html');
    const fixture=(markup,...scripts)=>'<!doctype html><meta charset=utf-8><body>'+markup+
        '<script>('+fixtures.toString()+')()</script>'+['../common/calendar',...scripts]
            .map(name=>'<script>'+code(name)+'</script>').join('');
    writeFileSync(file,fixture('<main id="workspace"></main>','kit','work'));
    writeFileSync(organizer,fixture('<p id="feedback"></p><section id="panel"></section>','../organizer'));
    const chrome=process.env.CHROME_BIN || (process.platform==='darwin'?
        '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome':'google-chrome');
    for(const route of ['?tab=calendar','#month','#notes','?room=team&section=tasks#rooms','?room=expired#rooms','?room=team&meeting=81#rooms','?room=team&task=9#rooms']) {
        const run=spawnSync(chrome,['--headless','--no-first-run','--disable-background-networking',
            '--disable-extensions','--disable-sync','--user-data-dir='+join(dir,'profile'),'--window-size=390,844',
            '--virtual-time-budget=1500','--dump-dom',pathToFileURL(route==='?tab=calendar'?organizer:file).href+route],{encoding:'utf8',timeout:30000});
        if(run.error)throw run.error;
        assert.equal(run.status,0,run.stderr.slice(-500));
        assert.match(run.stdout,/<body>WORKSPACE_OK<\/body>/,route+' '+run.stdout.slice(-450));
        console.log('PASS '+route);
    }
} finally {
    rmSync(dir,{recursive:true,force:true,maxRetries:3});
}
