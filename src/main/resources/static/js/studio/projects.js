(() => {
    const {api,el,button,row,panel,caption,field,select,dialog,notify}=Study;
    const {render:blocks,tools}=window.StudyBlocks;
    const link=(name,href)=>el('a',{class:'studio-btn',href},name);
    const title=name=>el('h2',{},name);
    const grow={class:'studio-grow'};
    const today=()=>new Date(Date.now()+32400000).toISOString().slice(0,10);
    const states=[['OPEN','예정'],['DOING','진행 중'],['DONE','완료']];
    const bodyField=(value='')=>el('textarea',{class:'note-body',maxlength:20000,'aria-label':'내용',
        placeholder:'한 줄에 한 블록씩 입력하세요. /를 누르면 블록을 선택할 수 있어요.'},value);

    // Align matching lines. Bound the matrix for long notes and still preserve matching edges.
    function compareLines(first,second) {
        const a=first?first.split('\n'):[], b=second?second.split('\n'):[];
        let i=0,j=0,m=a.length,n=b.length;
        const parts=[], merged=[];
        function emit(kind,lines) {
            if(!lines.length)return;
            parts.push({kind,text:lines.join('\n')});
            merged.push(...lines);
        }
        while(i<m && j<n && a[i]===b[j]){i++;j++;}
        emit(0,a.slice(0,i));
        while(m>i && n>j && a[m-1]===b[n-1]){m--;n--;}
        const width=n-j+1, size=(m-i+1)*width, offset=i*width+j;
        const cells=size<=250000?new Uint16Array(size):null;
        const at=(x,y)=>x*width+y-offset;
        if(cells)for(let x=m-1;x>=i;x--)for(let y=n-1;y>=j;y--)
            cells[at(x,y)]=a[x]===b[y]?1+cells[at(x+1,y+1)]:Math.max(cells[at(x+1,y)],cells[at(x,y+1)]);
        while(i<m || j<n) {
            const start=i, other=j;
            while(i<m && j<n && a[i]===b[j]){i++;j++;}
            if(i>start){emit(0,a.slice(start,i));continue;}
            while((i<m || j<n) && !(i<m && j<n && a[i]===b[j])) {
                if(j===n || i<m && (!cells || cells[at(i+1,j)]>=cells[at(i,j+1)]))i++;
                else j++;
            }
            emit(-1,a.slice(start,i));
            if(i>start && j>other)merged.push('');
            emit(1,b.slice(other,j));
        }
        emit(0,a.slice(m));
        return {parts,merged:merged.join('\n')};
    }

    function differences(first,second,left,right) {
        if(first===second)return caption('본문이 같아요.');
        const {parts}=compareLines(first,second);
        return el('div',{class:'project-diff'},parts.map(({kind,text})=>kind?
            el('div',{class:kind<0?'diff-before':'diff-after'},el('strong',{},kind<0?left:right),text):el('div',{},text)));
    }

    async function lockEditor(d,action) {
        if(d.inert)return;
        d.inert=true;
        try { await action(); }
        finally { d.inert=false; }
    }

    function editTemplate(refresh,original={},id,current) {
        const name=field('템플릿 이름',{...grow,maxlength:120,value:original.title||''});
        const body=bodyField(original.body);
        const d=dialog(id?'템플릿 수정':'비공개 템플릿 만들기',row(name),caption('체크 항목은 복제 시 새 할 일이 됩니다. 마감일은 항목 끝에 @+3 또는 @2027-01-10처럼 적으세요.'),
            current && panel(title('이전 버전 비교'),caption(current.title+' → '+original.title),
                differences(current.body,original.body,'현재 버전','복원할 버전')),
            tools(body),body,id && caption('수정하면 이전 공유 링크와 판매가 종료돼요. 구매자는 구매한 버전을 계속 사용해요.'),
            button('비공개로 저장',()=>lockEditor(d,async()=>{
                await api(id?'/templates/'+id:'/templates',id?'PUT':'POST',
                    {title:name.value,body:body.value,revision:original.revision||0});
                d.close(); refresh();
            }),'primary'));
        d.guard=()=>!d.inert && (name.value===(original.title||'') && body.value===(original.body||'') || confirm('작성을 취소할까요?'));
    }

    function clone(doc,source) {
        if(source.templateId)source.templateRevision=doc.revision;
        const start=field('시작일',{type:'date',value:today()});
        const key=crypto.randomUUID();
        const preview=button('복제 결과 미리보기',async()=>{
            if (!start.value)throw Error('시작일을 선택해 주세요.');
            const params=new URLSearchParams({start:start.value,...(source.templateId?source:{key:source.shareKey})});
            const steps=await api('/templates/preview?'+params);
            dialog('개인 할 일 '+steps.length+'개',...steps.map(s=>row(s.body,caption(s.due||'마감일 없음'))),
                caption('체크 항목을 제외한 본문은 프로젝트 메모에 들어가요.'));
        });
        return panel(doc.purchased && caption('구매한 버전'),title(doc.title),blocks(doc.body),caption('체크 표시를 초기화해 개인 할 일로 복사하고, 마감일이 있으면 일정에 표시해요.'),
            row(el('label',{},'시작일 ',start),preview,button('내 프로젝트로 복제',async()=>{
                const id=await api('/projects','POST',{key,...source,start:start.value||null});
                location.hash='projects/'+id;
            },'primary')));
    }

    async function templates(refresh) {
        const key=location.hash.split('/')[1];
        if (key) {
            const back=link('내 템플릿','#templates');
            if (!/^[\da-f]{8}(?:-[\da-f]{4}){3}-[\da-f]{12}$/i.test(key)) return [panel('잘못된 링크예요.',back)];
            try {
                const doc=await api('/templates/shared/'+key);
                if (doc.locked) return [back,window.TemplateStore.locked(doc,key,refresh)];
                return [back,clone(doc,{shareKey:key}),doc.purchased && window.TemplateStore.information(doc,key)].filter(Boolean);
            } catch(e) {
                if (e.status===404) return [panel('공유가 종료되었거나 삭제된 템플릿이에요.',back)];
                throw e;
            }
        }
        const list=await api('/templates');
        const example={title:'일주일 프로젝트',body:'# 이번 주 목표\n목표를 한 문장으로 정리해 보세요.\n- [ ] 범위 정하기 @+0\n- [ ] 중간 점검 @+3\n- [ ] 결과 정리 @+6\n# 회고\n다음에는 무엇을 바꿀까요?'};
        const search=field('이름·태그로 내 템플릿 찾기',{type:'search',...grow});
        const entries=[];
        search.oninput=()=>entries.forEach(({t,card})=>{
            card.hidden=!(t.title+' '+(t.tags||'')).toLowerCase().includes(search.value.trim().toLowerCase());
        });
        return [row(title('내 템플릿'),row(search),button('예시로 시작',()=>editTemplate(refresh,example)),
            button('＋ 만들기',()=>editTemplate(refresh),'primary')),
            caption('새 템플릿은 나만 볼 수 있어요. 링크 공유를 켜면 게시글에서도 첨부할 수 있어요.'),
            ...list.map(t=>{
                const path='/templates/'+t.id;
                const url=location.origin+'/studio#templates/'+t.shareKey;
                const preview=el('div');
                const copy=button('링크 복사',async()=>{
                    try { await navigator.clipboard.writeText(url); notify('링크를 복사했어요.'); }
                    catch { const input=field('공유 링크',{value:url,readonly:true}); preview.replaceChildren(input); input.select(); }
                });
                const saveOptions=(starred,tags)=>api(path+'/settings','PUT',{starred,tags,revision:t.revision}).then(refresh);
                const settings=el('details',{},el('summary',{},'관리 · 복제 '+(t.copies||0)+'회'),row(
                    button(t.starred?'즐겨찾기 해제':'즐겨찾기',()=>saveOptions(!t.starred,t.tags)),
                    button('태그 수정',()=>{
                        const input=field('카테고리와 태그',{value:t.tags||'',maxlength:120,...grow});
                        const modal=dialog('태그 편집',row(input),button('저장',async()=>{
                            await saveOptions(t.starred,input.value);modal.close();
                        }));
                    }),
                    button('이전 버전',async()=>{
                        const list=await api(path+'/versions');
                        const modal=dialog('이전 버전 · 최근 30개',...list.map(x=>row(button(x.savedAt.slice(0,16).replace('T',' ')+' · '+x.title,async()=>{
                            const [old,current]=await Promise.all([api(path+'/versions/'+x.id),api(path)]);
                            if(old.revision!==current.revision)throw Error('현재 버전이 바뀌었어요. 다시 열어 주세요.');
                            modal.close();
                            editTemplate(refresh,old,t.id,current);
                        }))),!list.length&&caption('이전 버전이 없어요.'),caption('이전 내용을 확인하고 비공개로 저장하면 복원됩니다.'));
                    }),t.price>0 && window.TemplateStore.settlement(t,refresh)));
                const card=panel(row(title((t.starred?'★ ':'')+t.title),caption(t.restricted?'운영 정책으로 이 버전의 공유 및 판매가 제한됐어요':t.paused?'판매 일시정지':t.price?'판매 중 · '+t.price.toLocaleString('ko-KR')+'원':t.shareKey?'링크 공유 중':'비공개')),row(
                    button('열기 · 복제',async()=>preview.replaceChildren(clone(await api(path),{templateId:t.id}))),
                    button('수정',async()=>editTemplate(refresh,await api(path),t.id)), t.shareKey && copy,
                    !t.restricted && !t.price && button('판매 등록',()=>window.TemplateStore.sell(t,refresh)),
                    (!t.restricted||t.shareKey) && button(t.price?'판매 종료':t.shareKey?'공유 중지':'링크 공유',async()=>{
                        if (!confirm(t.price?'판매를 종료할까요? 구매자는 구매한 버전을 계속 사용해요.':t.shareKey?'기존 링크를 만료할까요? 이미 복제된 프로젝트는 유지돼요.':
                            '링크가 있는 모든 회원이 내용을 보고 복제할 수 있어요. 공유할까요?')) return;
                        await api(path+'/share','PUT',{revision:t.revision,shared:!t.shareKey}); refresh();
                    }),button('삭제',async()=>{
                        if (confirm('템플릿과 공유 링크를 삭제할까요?')) { await api(path,'DELETE'); refresh(); }
                    },'danger')),t.tags&&caption(t.tags),settings,preview);
                entries.push({t,card});
                return card;
            }),...(!list.length?[panel('자주 쓰는 계획을 한 번 만들어 두고 필요할 때마다 복제해 보세요.')]:[])];
    }

    async function newProject() {
        const rooms=await api('/rooms');
        const name=field('프로젝트 이름',{...grow,maxlength:120});
        const team=select('참여 범위',[['','나만 보기'],...rooms.map(r=>[r.id,'채팅방 · '+r.name])]);
        const key=crypto.randomUUID();
        const d=dialog('새 프로젝트',row(name),team,caption('채팅방을 선택하면 해당 방의 현재 참여자와 앞으로 들어오는 참여자가 프로젝트를 볼 수 있어요.'),
            row(button('만들기',async()=>{
                const id=await api('/projects','POST',{title:name.value,room:team.value||null,key});
                d.close(); location.hash='projects/'+id;
            },'primary')));
    }

    function editor(p,change) {
        const name=field('프로젝트 이름',{...grow,maxlength:120,value:p.title,readonly:!p.manage});
        const body=bodyField(p.body);
        const path='/projects/'+p.id;
        const status=caption('변경 내용은 나만 보는 초안으로 임시저장돼요.');
        const revisions=el('div');
        let base=p.revision, key=crypto.randomUUID(), timer, saving=Promise.resolve(), changed=false;
        const payload=()=>({title:name.value,body:body.value,revision:base});
        const discard=button('저장 없이 닫기',()=>{
            if(confirm('저장되지 않은 편집 내용을 버리고 닫을까요?')) {
                clearTimeout(timer);
                d.close();
            }
        },'danger');
        discard.hidden=true;
        function editingLocked(action) {
            clearTimeout(timer);
            return lockEditor(d,action);
        }
        function draft() {
            const data={...payload(),key};
            saving=saving.then(()=>api(path+'/drafts','PUT',data)).then(()=>{
                if (key===data.key && name.value===data.title && body.value===data.body) {
                    status.textContent='내 초안 저장됨';
                    discard.hidden=true;
                }
                return true;
            }).catch(()=>{
                status.textContent='임시저장에 실패했어요. 다시 시도하거나 원문을 복사해 두세요.';
                discard.hidden=false;
                return false;
            });
            return saving;
        }
        function later() {
            changed=true;clearTimeout(timer);
            status.textContent='변경 사항이 있어요.';
            timer=setTimeout(draft,1200);
        }
        for(const input of [name,body])input.addEventListener('input',later);
        const recover=button('내 초안 복구',async()=>{
            const rows=await api(path+'/drafts');
            if(conflict || d.inert || !d.open)return;
            revisions.replaceChildren(...rows.map(x=>row(caption(x.savedAt.slice(0,16).replace('T',' ')),x.body.slice(0,65),
                button('불러오기',async()=>{
                    if(changed && !confirm('편집 중인 내용을 초안으로 저장한 뒤 불러올까요?'))return;
                    await editingLocked(async()=>{
                        if(changed && !(await draft()))return;
                        const latest=x.revision===base?null:await api(path);
                        key=changed && key===x.key ? crypto.randomUUID() : x.key;
                        if(p.manage)name.value=x.title;
                        body.value=x.body;
                        window.StudyBlocks.resetHistory(body);
                        base=x.revision;
                        changed=true;
                        revisions.replaceChildren();
                        status.textContent='불러온 초안을 확인하고 저장하세요.';
                        if(latest)compare(latest);
                    });
                }),button('폐기',async()=>{
                    if(confirm('이 초안을 지울까요?')){await api(path+'/drafts/'+x.key,'DELETE');revisions.replaceChildren();}
                }))),...(!rows.length?[caption('저장된 초안이 없어요.')]:[]));
        });
        function compare(latest) {
            conflict=true;
            save.hidden=recover.hidden=true;
            const delta=el('div');
            const updateDiff=()=>delta.replaceChildren(differences(latest.body,body.value,'최신 저장본','내 초안'));
            updateDiff();
            body.addEventListener('input',updateDiff);
            revisions.replaceChildren(panel(title('다른 사람이 저장한 최신 내용'),latest.title,delta,
                caption('편집창에는 내 초안이 남아 있어요. 두 내용을 확인한 뒤 저장해 주세요.'),
                row(button('최신 내용과 합치기',()=>{
                    const next=compareLines(latest.body,body.value).merged;
                    if(next.length>20000)throw Error('합친 내용이 20,000자를 넘어요.');
                    window.StudyBlocks.change(body,0,body.value.length,next);
                    accept();
                }),button('내 내용 유지',accept))));
            function accept(){
                body.removeEventListener('input',updateDiff);
                base=latest.revision;
                if(!p.manage)name.value=latest.title;
                revisions.replaceChildren();
                conflict=false;
                save.hidden=recover.hidden=false;
                later();
            }
        }
        let conflict=false;
        const save=button('저장',()=>editingLocked(async()=>{
            if(conflict)throw Error('최신 내용을 먼저 확인해 주세요.');
            await saving;
            try {await change('','PUT',{...payload(),draftKey:key},d);}
            catch(error) {
                await draft();
                if(error.status!==409)throw error;
                compare(await api(path));
            }
        }),'primary');
        const presence=caption('');
        const d=dialog('프로젝트 메모',row(name),tools(body),body,
            p.room && caption('이 채팅방의 참여자가 함께 읽고 수정해요.'),presence,status,row(recover,save,discard),revisions);
        if(p.room && !p.archived) {
            const tab=crypto.randomUUID();
            let stopped=false, pending=false;
            const update=async()=>{
                if(stopped || pending || !d.open || !d.isConnected)return;
                pending=true;
                try {
                    const names=await api(path+'/editors','PUT',{tab,editing:true});
                    presence.textContent=names.length?'함께 편집 중 · '+names.join(', '):'';
                } catch { presence.textContent=''; }
                finally { pending=false; }
            };
            const pulse=setInterval(update,12000);
            d.addEventListener('close',()=>{
                stopped=true; clearInterval(pulse);
                api(path+'/editors','PUT',{tab,editing:false},true).catch(()=>{});
            },{once:true});
            update();
        }
        d.guard=()=>{
            if(d.inert)return false;
            if(!changed)return true;
            if(confirm('내 초안을 저장한 뒤 닫을까요?')) {
                editingLocked(async()=>{ if(await draft())d.close(); });
            }
            return false;
        };
    }

    function newCard(p,change) {
        const body=field('할 일',{...grow,maxlength:255});
        const assignee=select('담당자',[['','나에게 배정'],...p.people.map(m=>[m.id,m.name])]);
        const date=field('마감일',{type:'date'});
        const d=dialog('할 일 추가',row(body),row(p.room && assignee,el('label',{},'마감일 ',date)),
            caption(p.room?'그룹 할 일에도 추가돼요.':'내 할 일에도 추가돼요.'),
            button('예정에 추가',()=>change('/cards','POST',
                {body:body.value,due:date.value||null,assignee:Number(assignee.value)||null},d),'primary'));
    }

    async function linkTask(path,change) {
        const list=el('div');
        const d=dialog('기존 할 일 연결',caption('프로젝트에 연결되지 않은 할 일만 표시해요.'),list);
        async function load(page) {
            const tasks=await api(path+'/available?page='+page);
            list.replaceChildren(...tasks.map(t=>row(button(t.body,()=>change('/links','POST',{kind:'TASK',sourceId:t.id},d)),
                t.due && caption(t.due))),row(page>0 && button('이전',()=>load(page-1)),
                !tasks.length && caption('연결할 할 일이 없어요.'), tasks.length===30 && button('다음',()=>load(page+1))));
        }
        try { await load(0); } catch (error) { d.close(); throw error; }
    }

    function boardId(value) {
        let id=value.trim();
        if (!/^[1-9]\d*$/.test(id)) {
            if (!/^(?:https?:\/\/|\/board\/view\?)/i.test(id)) return null;
            let url;
            try { url=new URL(id,location.origin); } catch { return null; }
            if (url.origin!==location.origin || url.username || url.password || url.pathname!=='/board/view') return null;
            const ids=url.searchParams.getAll('id');
            if (ids.length!==1 || !/^[1-9]\d*$/.test(ids[0])) return null;
            id=ids[0];
        }
        return Number.isSafeInteger(Number(id)) ? id : null;
    }

    async function attach(p,organizer,change) {
        const [posts,notes]=await Promise.all([organizer('/bookmarks'),p.room?[]:api('/notes')]);
        const picker=select('연결할 자료',[...posts.map(b=>['BOARD/'+b.id,'글 · '+(b.text||b.author||b.id).toString().slice(0,55)]),
            ...notes.filter(n=>n.role==='OWNER').map(n=>['MEMO/'+n.id,'메모 · '+n.title])]);
        const url=field('또는 게시글 번호 / 주소',grow);
        const d=dialog('자료 연결',caption(p.room?'게시글은 열람 권한이 있는 참여자에게만 보여요.':'저장한 게시글이나 내 메모를 선택하세요.'),
            row(picker),row(url),button('연결',()=>{
                const [kind,id]=url.value.trim()?['BOARD',boardId(url.value)]:picker.value.split('/');
                if (url.value.trim() && !id) throw Error('이 사이트의 게시글 주소나 올바른 게시글 번호를 입력해 주세요.');
                if (!id) throw Error('연결할 자료를 선택해 주세요.');
                return change('/links','POST',{kind,sourceId:Number(id)},d);
            },'primary'));
    }

    function source(p,card) {
        return p.room ? '/studio?room='+encodeURIComponent(p.room)+'&task='+card.taskId+'#rooms':'/todo?task='+card.taskId;
    }

    function kanban(p,change,unlink) {
        let dragging;
        const move=async(card,state)=>{
            if (!card?.editable || state===card.state) return;
            try { await change('/cards/'+card.id,'PUT',{state,from:card.state,revision:card.revision}); }
            catch(e) { notify(e); return false; }
        };
        const item=(card,index,group)=>{
            const path='/cards/'+card.id;
            const swap=other=>change(path+'/position','PUT',{adjacent:other.id});
            const describe=()=>{
                const description=bodyField(card.description||'');
                description.maxLength=4000;
                const d=dialog('카드 설명',title(card.body),tools(description),description,
                    button('저장',()=>lockEditor(d,()=>change(path+'/description','PUT',
                        {description:description.value,itemRevision:card.itemRevision},d)),'primary'));
                d.guard=()=>!d.inert && (description.value===(card.description||'') || confirm('변경한 설명을 버릴까요?'));
            };
            const picker=select('상태 변경 · '+card.body,states,card.state);
            picker.disabled=!card.editable;
            picker.onchange=async()=>{
                picker.disabled=true;
                if (await move(card,picker.value)===false) { picker.value=card.state; picker.disabled=false; }
            };
            const article=el('article',{class:'kanban-card',draggable:String(card.editable)},
                el('a',{href:source(p,card)},card.body),caption(card.assignee),
                card.due && el('time',{datetime:card.due,class:card.due<today() && card.state!=='DONE'?'overdue':''},card.due),
                card.description&&blocks(card.description,undefined,card.editable?
                    description=>change(path+'/description','PUT',{description,itemRevision:card.itemRevision}):null),
                row(picker,unlink(card)),
                row(card.editable&&button('설명',describe),p.manage&&index>0&&button('위',()=>swap(group[index-1])),
                    p.manage&&index+1<group.length&&button('아래',()=>swap(group[index+1]))));
            article.ondragstart=e=>{if (card.editable) {dragging=card;e.dataTransfer.setData('text/plain',String(card.id));}};
            article.ondragend=()=>{dragging=null;};
            return article;
        };
        return el('div',{class:'kanban'},states.map(([state,label])=>{
            const cards=p.cards.filter(c=>c.state===state);
            const lane=el('section',{class:'kanban-lane','data-state':state},
                row(el('h3',{},label),caption(cards.length+'개')),...cards.map(item));
            lane.ondragover=e=>{if (dragging) e.preventDefault();};
            lane.ondrop=e=>{if (dragging) {e.preventDefault();move(dragging,state);dragging=null;}};
            return lane;
        }));
    }

    async function projects(refresh,organizer) {
        const id=location.hash.split('/')[1];
        if (!id || !/^\d+$/.test(id)) {
            const list=await api('/projects');
            const grid=el('div',{class:'project-grid'});
            function show(archived) {
                const items=list.filter(x=>Boolean(x.archived)===archived);
                grid.replaceChildren(...items.map(p=>el('a',{href:'#projects/'+p.id,class:'studio-panel'},
                    caption(p.room?'채팅방 공동 작업':'개인'),title(p.title),'열기 →')),
                    ...(list.length&&!items.length?[caption('프로젝트가 없어요.')]:[]));
            }
            show(false);
            return [row(title('내 프로젝트'),link('템플릿으로 시작','#templates'),button('＋ 프로젝트',newProject,'primary')),
                row(button('진행 중',()=>show(false)),button('보관한 프로젝트',()=>show(true))),grid,
                ...(!list.length?[panel('개인 프로젝트를 만들거나 채팅방 사람들과 계획을 세워 보세요.')]:[])];
        }
        const path='/projects/'+id;
        const p=await api(path);
        async function change(sub,method,input,d) {
            await api(path+sub,method,input);
            d?.close(); await refresh();
        }
        const unlink=item=>item.removable && button('해제',()=>{
            if (confirm('프로젝트에서 연결을 해제할까요? 원본은 유지돼요.')) return change('/items/'+item.id,'DELETE');
        });
        const done=p.cards.filter(c=>c.state==='DONE').length;
        const board=el('div');
        const who=select('담당자',[['','모든 담당자'],...p.people.map(m=>[m.id,m.name])]);
        const due=select('마감일 필터',[['','전체 마감일'],['late','기한 지남'],['today','오늘 마감'],['none','마감일 없음']]);
        function draw(){
            const cards=p.cards.filter(c=>(!who.value||String(c.assigneeId)===who.value) &&
                (!due.value || (due.value==='none'?!c.due:due.value==='today'?c.due===today():c.due&&c.due<today()&&c.state!=='DONE')));
            board.replaceChildren(kanban({...p,cards},change,unlink));
        }
        who.onchange=due.onchange=draw;
        draw();
        const history=button('변경 이력',async()=>{
            const list=await api(path+'/history');
            dialog('최근 변경 50건',...list.map(x=>row(caption(x.time.slice(0,16).replace('T',' ')),x.actor,x.text)),
                !list.length && caption('변경 기록이 없어요.'));
        });
        const dates=p.cards.filter(c=>c.due).sort((a,b)=>a.due.localeCompare(b.due));
        return [row(link('← 프로젝트','#projects'),p.room && link('채팅방 열기','/chat/chatRoom?roomId='+encodeURIComponent(p.room))),
            panel(row(title(p.title),button('메모 수정',()=>editor(p,change))),
                caption(p.room?'함께하는 사람 · '+p.people.map(m=>m.name).join(', '):'나만 보는 프로젝트'),
                p.body && blocks(p.body), row(el('progress',{max:p.cards.length||1,value:done,'aria-label':'완료한 할 일'}),
                    caption(done+' / '+p.cards.length+' 완료'))),
            row(title('칸반 보드'),button('기존 할 일 연결',()=>linkTask(path,change)),button('＋ 할 일',()=>newCard(p,change),'primary')),
            row(p.room&&who,due,history),board,
            panel(title('마감 일정'),...dates.map(c=>row(el('time',{datetime:c.due},c.due),link(c.body,source(p,c)),caption(c.assignee))),
                !dates.length && caption('마감일을 지정한 할 일이 여기에 표시돼요.')),
            panel(row(title('연결한 자료'),button('＋ 자료',()=>attach(p,organizer,change))),
                ...p.links.map(l=>row(link((l.kind==='BOARD'?'게시글 · ':'메모 · ')+(l.title||l.sourceId),
                    (l.kind==='BOARD'?'/board/view?id=':'/memos?memoId=')+l.sourceId),unlink(l))),
                !p.links.length && caption(p.room?'게시글을 연결할 수 있어요.':'게시글이나 내 메모를 연결할 수 있어요.')),
            ...(p.manage?[row(button('템플릿으로 저장',async()=>editTemplate(refresh,await api(path+'/template'))),
                button(p.archived?'보관 해제':'보관하기',()=>change('/archive','PUT',{archived:!p.archived}))),
                button('프로젝트 삭제',async()=>{
                if (!confirm('프로젝트 메모와 연결을 삭제할까요? 기존 할 일과 자료는 유지돼요.')) return;
                await api(path,'DELETE'); location.hash='projects';
            },'danger')]:[])];
    }
    window.StudyProjects={projects,templates};
})();
