// Plain text remains the source of truth for autosave, revisions and older clients.
(() => {
    if (window.StudyBlocks) return;
    const check = /^(\s*- \[)([ xX])(\]\s+)(.*)$/;
    function checkedLine(raw, done) {
        return raw.replace(check, (_, prefix, _mark, space, body) => prefix + (done ? 'x' : ' ') + space + body);
    }

    const template = /^\[템플릿] (\/studio#templates\/[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12})$/i;
    const challenge = /^\[챌린지] (\/studio#challenges\/[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12})$/i;
    const board = /^\[게시글] (\/board\/view\?id=[1-9]\d*)$/;
    const commands = {
        텍스트:'텍스트', 제목:'# 제목', 체크리스트:'- [ ] 확인할 내용', 이미지:'![사진 설명](https://)',
        코드:'```\n코드\n```', 인용문:'> 인용문', 구분선:'---', 표:'| 항목 | 내용 |\n| --- | --- |\n| 이름 | 값 |',
        링크:'[링크 이름](https://)', '할 일':'- [ ] 할 일 @+0', 일정:'- [ ] 일정 @'+new Date(Date.now()+32400000).toISOString().slice(0,10),
        '게시글 첨부':'', 템플릿:'', 챌린지:''
    };

    // The template importer and older clients toggle code on every line starting with ```.
    // Mark escaped blocks explicitly so existing literal backslashes stay intact.
    const escapedFences=' {escaped-fences}';
    function serializeCode(prefix, body, suffix) {
        const header = prefix.endsWith(escapedFences+'\n') ? prefix.slice(0,-escapedFences.length-1) : prefix.slice(0,-1);
        if (!/^[^\S\n]*```/m.test(body)) return header+'\n'+body+suffix;
        return header+escapedFences+'\n'+body.replace(/^([^\S\n]*)(\\*```)/gm,'$1\\$2')+suffix;
    }

    function parse(value, {memo = false} = {}) {
        const lines = value.split(/\r?\n/);
        const result = [];
        for (let i=0; i<lines.length; i++) {
            const start=i, line=lines[i];
            let kind='text', text=line, url, done;
            const match = check.exec(line);
            if (line.trimStart().startsWith('```')) {
                let end=i+1;
                while (end<lines.length && !lines[end].trimStart().startsWith('```')) end++;
                // An unfinished fence stays editable without hiding subsequent memo blocks.
                if (end<lines.length || !memo) {
                    kind='code';
                    text=lines.slice(start+1,end).join('\n');
                    if (line.endsWith(escapedFences)) text=text.replace(/^([^\S\n]*)\\(\\*```)/gm,'$1$2');
                    i=Math.min(end,lines.length-1);
                }
            } else if (/^\|.*\|$/.test(line)) {
                kind='table';
                while (/^\|.*\|$/.test(lines[i+1]||'')) i++;
            } else if (match) {
                kind='check'; text=match[4]; done=match[2]!==' ';
            } else if (/^#{1,3} /.test(line)) {
                kind='title'; text=line.replace(/^#+ /,'');
            } else if (line.startsWith('> ')) {
                kind='quote'; text=line.slice(2);
            } else if (line==='---') kind='rule';
            else if (template.test(line)) {
                kind='template'; url=template.exec(line)[1]; text='템플릿 열기 · 내 작업실에 복제';
            } else if (challenge.test(line)) {
                kind='link'; url=challenge.exec(line)[1]; text='챌린지 보기 · 참여하기';
            } else if (board.test(line)) {
                kind='link'; url=board.exec(line)[1]; text='게시글 보기';
            } else {
                const link=/^(!?)\[([^\]]*)]\((https?:\/\/[^\s]+)\)$/i.exec(line);
                if (link) {
                    kind=link[1]?'image':'link'; text=link[2]||link[3]; url=link[3];
                }
            }
            result.push({kind,text,done,url,raw:lines.slice(start,i+1).join('\n')});
        }
        return result;
    }

    function draw(b, toggle) {
        const {el}=window.Study;
        switch(b.kind) {
            case 'title': return el('strong',{class:'block-heading'},b.text);
            case 'quote': return el('blockquote',{},b.text);
            case 'rule': return el('hr');
            case 'code': return el('code',{},b.text);
            case 'table': return el('div',{class:'block-table'},el('table',{},el('tbody',{},
                b.raw.split('\n').map(line=>line.slice(1,-1).split('|'))
                    .filter((cells,i)=>i!==1 || !cells.every(cell=>/^:?-{3,}:?$/.test(cell.trim())))
                    .map((cells,n)=>el('tr',{},cells.map(cell=>
                        el(n?'td':'th',{},cell.trim().replaceAll('&#124;', '|').replaceAll('&amp;', '&'))))))));
            case 'check': return el('label',{class:'block-check'},el('input',{type:'checkbox',checked:b.done,disabled:!toggle,
                onchange:event=>toggle?.(event.target.checked)}),el('span',{},b.text));
            case 'image': {
                // Avoid contacting third-party image hosts until the reader opts in.
                const a=el('a',{href:b.url,rel:'noreferrer'},'사진 · '+b.text);
                if (b.url.startsWith('https://')) a.onclick=e=>{
                    e.preventDefault();
                    const img=el('img',{alt:b.text,referrerpolicy:'no-referrer',loading:'lazy',src:b.url});
                    img.onerror=()=>img.replaceWith(a);
                    a.replaceWith(img);
                };
                return a;
            }
            case 'template': case 'link': return el('a',{class:'block-'+b.kind,href:b.url,rel:'noreferrer'},b.text);
            default: return el('span',{},b.text||'\u00a0');
        }
    }

    function render(value,blocks=parse(value),onCheck) {
        // Fall back to readable source for unusually long lists instead of mounting thousands of controls.
        const {el,button}=window.Study;
        const root=el('div',{class:'block-view'});
        if(blocks.length>500) { root.textContent=value; return root; }
        const entries=[], parents=[{level:0,node:root}];
        const menu=el('details',{class:'block-index'},el('summary',{},'목차'));
        for(const [index,b] of blocks.entries()) {
            if(b.kind!=='title') {
                const toggle=b.kind==='check' && onCheck ? async done=>{
                    const lines=blocks.map(x=>x.raw);
                    lines[index] = checkedLine(b.raw, done);
                    root.inert=true;
                    try { await onCheck(lines.join('\n')); }
                    catch(error) {
                        root.inert=false;
                        control.querySelector('input').checked=b.done;
                        window.Study.notify(error);
                    }
                } : null;
                const control=draw(b,toggle);
                parents.at(-1).node.append(control);
                continue;
            }
            const level=b.raw.indexOf(' ');
            while(parents.at(-1).level>=level)parents.pop();
            const title=el('summary',{},draw(b));
            const group=el('details',{class:'block-section',open:true},title);
            parents.at(-1).node.append(group);
            const ancestors=parents.slice(1);
            entries.push(button(b.text,()=>{
                for(const p of ancestors)p.node.open=true;
                group.open=true;
                title.focus();
                title.scrollIntoView({block:'center'});
            }));
            parents.push({level,node:group});
        }
        if(entries.length>1) {
            menu.append(el('div',{class:'studio-row'},entries));
            root.replaceChildren(menu,...root.children);
        }
        return root;
    }

    const histories=new WeakMap();
    function resetHistory(input) {
        const history=histories.get(input);
        history?.reset();
        history?.editor?.reset();
    }

    function editorHistory(input) {
        const {el}=window.Study;
        const past=[], future=[];
        let last=input.value, typed=0;
        const undo=el('button',{type:'button',class:'studio-btn'},'실행 취소');
        const redo=el('button',{type:'button',class:'studio-btn'},'다시 실행');
        function sync() {
            undo.disabled=!past.length;
            redo.disabled=!future.length;
        }
        function reset() {
            past.length=future.length=typed=0;
            last=input.value;
            sync();
        }
        function record(typing) {
            if(input.value===last)return;
            const now=Date.now();
            if(!typing || !typed || now-typed>=800) {
                past.push(last);
                if(past.length>50)past.shift();
            }
            typed=typing?now:0;
            last=input.value;
            future.length=0;
            sync();
        }
        function restore(from,to) {
            if(input.disabled || input.readOnly || !from.length)return;
            if(input.value!==last)return reset();
            typed=0;
            to.push(last);
            input.value=last=from.pop();
            sync();
            input.dispatchEvent(new Event('input',{bubbles:true}));
            input.focus();
        }
        undo.onclick=()=>restore(past,future);
        redo.onclick=()=>restore(future,past);
        function shortcut(event) {
            if(event.isComposing || !(event.ctrlKey||event.metaKey) || event.altKey)return;
            const key=event.key.toLowerCase();
            if(key!=='z' && key!=='y')return;
            event.preventDefault();
            if(key==='y'||event.shiftKey)redo.onclick(); else undo.onclick();
        }
        function beforeInput(event) {
            if(last!==input.value)reset();
            if(event.cancelable && ['historyUndo','historyRedo'].includes(event.inputType)) {
                event.preventDefault();
                if(event.inputType==='historyUndo')undo.onclick(); else redo.onclick();
            }
        }
        input.addEventListener('keydown',shortcut);
        input.addEventListener('beforeinput',beforeInput);
        input.addEventListener('input',()=>record(true));
        const history={reset,record,shortcut,beforeInput,undo,redo};
        histories.set(input,history);
        reset();
        return history;
    }

    function change(input, start, end, value) {
        if (input.disabled || input.readOnly || !input.isConnected) throw Error('먼저 편집할 수 있는 상태인지 확인해 주세요.');
        if (input.maxLength>0 && input.value.length-end+start+value.length>input.maxLength)
            throw Error(input.maxLength.toLocaleString()+'자까지 입력할 수 있어요.');
        input.setRangeText(value,start,end,'end');
        histories.get(input)?.record(false);
        input.dispatchEvent(new Event('input',{bubbles:true}));
        input.focus();
    }

    function preview(input) {
        const {el,button,row,dialog}=window.Study;
        const source=input.value, blocks=parse(source);
        if (blocks.length>500) throw Error('블록 미리보기는 500개까지 지원해요. 본문에서 직접 편집해 주세요.');
        const list=el('div',{class:'block-view block-sort'});
        const past=[],future=[];
        const serialize=()=>blocks.map(b=>b.raw).join('\n');
        function remember() {
            past.push(serialize());
            if(past.length>50) past.shift();
            future.length=0;
            undo.disabled=false; redo.disabled=true;
        }
        function restore(from,to) {
            if(!from.length)return;
            to.push(serialize());
            const previous=from.pop();
            blocks.splice(0,blocks.length,...(previous?parse(previous):[]));
            refresh();
        }
        const undo=el('button',{type:'button',class:'studio-btn'},'실행 취소');
        const redo=el('button',{type:'button',class:'studio-btn'},'다시 실행');
        undo.onclick=()=>restore(past,future);
        redo.onclick=()=>restore(future,past);
        let dragged;
        const d=dialog('블록 편집',row(undo,redo),list, button('적용',()=>{
            if (input.value!==source) throw Error('원본이 변경됐어요. 다시 열어 주세요.');
            change(input,0,source.length,blocks.map(b=>b.raw).join('\n'));
            d.close();
        },'primary'));
        function edit(index) {
            const area=el('textarea',{class:'note-body',maxlength:input.maxLength>0?input.maxLength:20000,
                'aria-label':'블록 내용'},blocks[index].raw);
            const editor=dialog('블록 내용 수정',area,button('확인',()=>{
                const replacement=parse(area.value);
                if (blocks.length-1+replacement.length>500) throw Error('미리보기는 500블록까지 편집할 수 있어요.');
                remember();
                blocks.splice(index,1,...replacement);
                refresh();
                editor.close();
            },'primary'));
            area.focus();
        }
        function refresh() {
            undo.disabled=!past.length;
            redo.disabled=!future.length;
            const move=(from,to)=>{
                if(from===to || from==null)return;
                remember();
                blocks.splice(to,0,blocks.splice(from,1)[0]); refresh();
            };
            list.replaceChildren(...blocks.map((b,i)=>{
                const entry=el('div',{class:'block-entry',draggable:'true'},draw(b,done=>{
                    remember();
                    b.done=done;
                    b.raw = checkedLine(b.raw, done);
                }),row(button('편집',()=>edit(i)),button('복제',()=>{
                    if(blocks.length>=500)throw Error('500블록까지만 편집할 수 있어요.');
                    remember(); blocks.splice(i+1,0,{...b}); refresh();
                }),i>0 && button('위',()=>move(i,i-1)),i<blocks.length-1 && button('아래',()=>move(i,i+1)),
                    button('삭제',()=>{remember();blocks.splice(i,1);refresh();},'danger')));
                entry.ondragstart=e=>{dragged=i;e.dataTransfer.setData('text/plain',String(i));};
                entry.ondragover=e=>{if(dragged!=null)e.preventDefault();};
                entry.ondrop=e=>{e.preventDefault();move(dragged,i);dragged=null;};
                entry.ondragend=()=>{dragged=null;};
                return entry;
            }));
        }
        refresh();
    }

    function snippet(name,selected) {
        if (!selected) return commands[name];
        switch (name) {
            case '텍스트': return selected;
            case '제목': return '# '+selected;
            case '인용문': return selected.split('\n').map(line=>'> '+line).join('\n');
            case '체크리스트': return selected.split('\n').map(line=>'- [ ] '+line).join('\n');
            case '코드': return '```\n'+selected+'\n```';
            case '할 일': case '일정': {
                const date=commands[name].slice(commands[name].lastIndexOf('@'));
                return selected.split('\n').map(line=>'- [ ] '+line+' '+date).join('\n');
            }
            case '이미지': return '!['+selected+'](https://)';
            case '링크': return '['+selected+'](https://)';
            default: return commands[name];
        }
    }

    function insertMenu(input, direct, slashStart, attach) {
        const {api, button, caption, dialog, field, row} = window.Study;
        const source=input.value, start=slashStart??input.selectionStart, end=input.selectionEnd;
        const choices=row();
        const d=dialog(attach ? direct : '블록 추가',choices,
            !attach && caption('줄 처음에 /를 입력해 열 수 있어요. 할 일의 @+2는 복제 시작일 이틀 뒤예요.'));
        function insert(value,placeholder) {
            if (input.value!==source) throw Error('원본이 변경됐어요. 다시 열어 주세요.');
            if (attach) {
                if (attach(value)) d.close();
                return;
            }
            const prefix=start && source[start-1]!=='\n'?'\n':'';
            const suffix=source[end]==='\n'?'':'\n';
            change(input,start,end,prefix+value+suffix);
            d.close();
            input.focus();
            const marker=placeholder ? value.indexOf(placeholder) : -1;
            if (marker>=0) {
                const offset=start+prefix.length+marker;
                input.setSelectionRange(offset,offset+placeholder.length);
            }
        }
        async function choose(key) {
            if (key==='템플릿') {
                const list=(await api('/templates')).filter(t=>t.shareKey);
                choices.replaceChildren(...list.map(t=>button((t.price?'유료 · ':'')+t.title,()=>insert('[템플릿] /studio#templates/'+t.shareKey))),
                    !list.length ? caption('내 작업실에서 먼저 템플릿 링크를 공유해 주세요.') : caption('유료 템플릿은 구매 후 복제할 수 있어요.'));
            } else if (key==='챌린지') {
                const list=(await api('/challenges')).filter(c=>c.owner && c.scope==='LINK' && !c.ended);
                choices.replaceChildren(...list.map(c=>button(c.title,()=>insert('[챌린지] /studio#challenges/'+c.code))),
                    caption(list.length?'게시글을 보는 회원이 참여할 수 있어요.':'내 작업실에서 링크 초대 챌린지를 만들어 주세요.'));
            } else if (key==='게시글 첨부') {
                const url=field('게시글 주소 또는 번호');
                choices.replaceChildren(url,button('첨부',()=>{
                    const id=url.value.trim().match(/^(?:https?:\/\/[^/]+)?(?:\/board\/view\?id=)?([1-9]\d*)$/)?.[1];
                    if (!id) throw Error('게시글 주소를 확인해 주세요.');
                    insert('[게시글] /board/view?id='+id);
                }));
                url.focus();
            } else {
                const selection=slashStart==null ? source.slice(start,end) : '';
                const hints={텍스트:'텍스트',제목:'제목',체크리스트:'확인할 내용',코드:'코드',인용문:'인용문',
                    이미지:'https://',링크:'https://','할 일':'할 일',일정:'일정'};
                insert(snippet(key,selection),selection?'':hints[key]);
            }
        }
        if (!attach) for (const name of Object.keys(commands)) choices.append(button(name,()=>choose(name)));
        if (direct) choose(direct).catch(window.Study.notify);
    }

    function asTemplate(input) {
        const {api,button,dialog,field,el,caption,notify}=window.Study;
        const title=field('템플릿 이름',{maxlength:120,value:document.getElementById('memo-title')?.value||''});
        const picked=input.value.slice(input.selectionStart,input.selectionEnd);
        const body=el('textarea',{class:'note-body',maxlength:20000,'aria-label':'템플릿 내용'},picked||input.value);
        const d=dialog('비공개 템플릿 만들기',caption(picked?'선택한 부분만 복사해요.':'메모 전체를 복사해요. 저장 전에 내용을 확인하세요.'),title,body,
            button('내 템플릿에 저장',async()=>{
                await api('/templates','POST',{title:title.value,body:body.value,revision:0});
                d.close(); notify('내 작업실의 프로젝트 메뉴에 저장했어요.');
            },'primary'));
    }

    function sendExcerpt(input) {
        const value=input.value.slice(input.selectionStart,input.selectionEnd);
        if (!value.trim() || value.length>8000) throw Error('게시글로 보낼 부분을 8,000자 이내로 선택해 주세요.');
        const owner=document.getElementById('memo-app').dataset.owner;
        if (!owner) throw Error('로그인 정보를 확인해 주세요.');
        if (!confirm('선택한 부분만 게시글 작성 화면으로 가져갈까요? 첨부 파일과 공개 범위를 확인한 뒤 직접 게시할 수 있어요.')) return;
        sessionStorage.setItem('memo-to-post',JSON.stringify({owner,value,at:Date.now()}));
        location.assign('/board/write#excerpt');
    }

    function excerpt(input) {
        if (location.hash!=='#excerpt') return;
        const data=sessionStorage.getItem('memo-to-post');
        sessionStorage.removeItem('memo-to-post');
        if (!data) return;
        const saved=JSON.parse(data);
        if (input.form.dataset.draftKey!=='board:'+saved.owner || Date.now()-saved.at>120000) return;
        const add=window.Study.button('파일 선택 후 메모 발췌문 추가',()=>{
            change(input,input.value.length,input.value.length,(input.value?'\n':'')+saved.value);
            add.remove();
        });
        input.before(add);
    }

    function tools(input, mode) {
        const {button,row,notify}=window.Study;
        const history=editorHistory(input);
        function add(name,slashStart) {
            if (!history.editor) return insertMenu(input,name,slashStart);
            if (history.editor.active()) return history.editor.insert();
            return history.editor.insertFromSource(name,slashStart);
        }
        input.addEventListener('keydown',event=>{
            if (event.isComposing || event.key!=='Enter' || event.shiftKey || input.readOnly || input.disabled) return;
            const line=input.value.slice(0,input.selectionStart).split('\n').pop();
            const name=line.startsWith('/') ? line.slice(1).trim() : '';
            if (Object.hasOwn(commands,name)) {
                event.preventDefault();
                add(name,input.selectionStart-line.length);
            }
        });
        input.addEventListener('input',event=>{
            if (event.data==='/' && /(^|\n)\/$/.test(input.value.slice(0,input.selectionStart)))
                add(null,input.selectionStart-1);
        });
        const open=action=>()=>{
            if (input.disabled || input.readOnly) return notify(mode==='post'?'먼저 사진이나 동영상을 선택해 주세요.':'편집이 가능한지 확인해 주세요.');
            action();
        };
        const previewButton=button('미리보기 · 체크',open(()=>preview(input)));
        if ((mode==='memo' || mode==='memo-dialog') && window.MemoBlockEditor) {
            history.editor=window.MemoBlockEditor(input,{
                history,parse:value=>parse(value,{memo:true}),draw,previewButton,commands:Object.keys(commands),
                attach:(name,insert)=>insertMenu(input,name,null,insert),
                change:(start,end,value)=>change(input,start,end,value)
            });
            if (mode==='memo') input.after(history.editor.root);
        }
        const bar=row(button('＋ 블록',open(add)),
            history.editor?.toggle,previewButton,history.undo,history.redo,
            mode==='post' && button('템플릿 첨부',open(()=>insertMenu(input,'템플릿'))),
            mode==='post' && button('챌린지 첨부',open(()=>insertMenu(input,'챌린지'))),
            mode==='memo' && button('템플릿 저장',open(()=>asTemplate(input))),
            mode==='memo' && button('선택 → 게시글',open(()=>sendExcerpt(input))));
        bar.classList.add('block-tools');
        return bar;
    }

    // Studio dialogs create their children before they are attached to the document.
    function memoEditor(input) {
        const bar=tools(input,'memo-dialog');
        return window.Study.el('div',{class:'memo-block-host'},bar,input,histories.get(input).editor?.root);
    }

    window.StudyBlocks={parse,render,tools,snippet,change,resetHistory,memoEditor,serializeCode};
    const note=document.getElementById('memo-content');
    if (note) note.before(tools(note,'memo'));
    const post=document.querySelector('#boardWriteForm textarea#content');
    if (post) {
        post.before(tools(post,'post'));
        try { excerpt(post); } catch { window.Study.notify('메모 발췌문을 불러오지 못했어요.'); }
    }
})();
