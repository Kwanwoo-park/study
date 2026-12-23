(() => {
    const {api,el,row,panel,button,field,caption,dialog}=window.Study;
    const won=n=>Number(n).toLocaleString('ko-KR')+'원';
    const open=(label,key)=>el('a',{class:'studio-btn',href:'#templates/'+key},label);

    function payment(title,doc,selling,submit) {
        const select=el('select',{'aria-label':selling?'정산 계좌':'결제 계좌'});
        const status=el('div',{role:'status',class:'studio-caption'});
        const preview=field('판매 소개 · 120자 이내',{maxlength:120,class:'studio-grow'});
        const price=field('판매가 · 원',{type:'number',min:1,max:1000000,step:1,value:selling?'':doc.price});
        let accounts=[];
        const action=button(selling?'판매 등록':won(doc.price)+' 결제',async()=>{
            const amount=Number(price.value);
            const account=accounts[select.selectedIndex];
            if (!account || select.disabled) throw Error('활성 입출금 계좌를 선택해 주세요.');
            if (!Number.isInteger(amount) || amount<1 || amount>1000000) throw Error('1원부터 100만 원까지 입력해 주세요.');
            if (selling && !preview.value.trim()) throw Error('구매 전 보여 줄 소개를 입력해 주세요.');
            if (!selling && account.amount<doc.price) throw Error('잔액이 부족해요.');
            const message=selling?'기존 공유 링크를 만료하고 스토어에 '+won(amount)+'으로 공개할까요?':
                '모의 계좌 끝자리 '+account.account.slice(-4)+'에서 '+won(doc.price)+'을 결제할까요?';
            if (!confirm(message)) return;
            const data=selling?{preview:preview.value,price:amount,payoutAccount:account.account,revision:doc.revision}:
                {account:account.account,expectedPrice:doc.price};
            select.disabled=true;
            try { await submit(data); d.close(); }
            finally { select.disabled=false; }
        },'primary');
        const d=dialog(title,el('h3',{},doc.title),
            selling?row(preview,price):el('p',{},doc.preview),
            caption(selling?'모의 계좌로 판매 대금이 입금돼요. 기존 구매자는 판매 종료 뒤에도 구매 당시 사본을 사용할 수 있어요.':
                '현재 버전을 구매해요. 구매 내역에서 언제든 개인 프로젝트로 복제할 수 있어요.'),
            row(select),status,row(action));
        action.disabled=true;
        window.BoardPayment.loadAccounts(select,status).then(data=>{
            if (!data || !d.open) return;
            accounts=data.accounts;
            function balance() {
                const n=accounts[select.selectedIndex].amount;
                action.disabled=!selling && n<doc.price;
                status.textContent=selling?'본인 명의의 모의 입출금 계좌를 선택하세요.':
                    n<doc.price?'잔액이 '+won(doc.price-n)+' 부족해요.':'결제 후 잔액 '+won(n-doc.price);
            }
            select.onchange=balance;
            balance();
        });
    }

    function sell(doc,refresh) {
        payment('템플릿 판매 등록',doc,true,async data=>{
            await api('/templates/'+doc.id+'/sale','PUT',data);
            await refresh();
        });
    }

    function accountDialog(label,description,submit,extra) {
        const selector=el('select',{'aria-label':'모의 계좌'});
        const status=caption('');
        let accounts=[];
        const action=button(label,async()=>{
            const account=accounts[selector.selectedIndex];
            if(!account || !confirm(description+' · 계좌 끝자리 '+account.account.slice(-4)+'로 진행할까요?'))return;
            await submit(account.account);
            d.close();
        },'primary');
        action.disabled=true;
        const d=dialog(label,description,extra,row(selector),status,row(action));
        window.BoardPayment.loadAccounts(selector,status).then(data=>{
            if(!data || !d.open)return;
            accounts=data.accounts;
            action.disabled=false;
        });
    }

    function settlement(t,refresh) {
        const update=async(pause,account)=>{
            await api('/templates/'+t.id+'/settlement','PUT',{pause,account,revision:t.revision});
            await refresh();
        };
        return row(!t.paused && button('판매 일시정지',()=>update(true)),
            button(t.paused?'계좌 선택 후 판매 재개':'정산 계좌 변경',()=>accountDialog('정산 계좌 선택',
                '판매가 '+won(t.price)+' · 기존 구매자와 링크를 유지해요',number=>update(false,number))));
    }

    function information(doc,key) {
        const reviews=button('구매자 리뷰',()=>{
            const list=el('div');
            dialog('구매자 리뷰',list);
            async function load(page) {
                const values=await api('/templates/shared/'+key+'/reviews?page='+page);
                list.replaceChildren(...values.map(x=>panel('★'.repeat(x.rating),el('p',{},x.text))),
                    row(!values.length&&caption('작성된 리뷰가 없어요.'),page>0&&button('이전',()=>load(page-1)),
                        values.length===20&&button('다음',()=>load(page+1))));
            }
            return load(0);
        });
        return row(reviews,doc.sourceId>0 && el('a',{class:'studio-btn',
            href:'/report?targetType=TEMPLATE&targetId='+encodeURIComponent(key)},'템플릿 신고'));
    }

    function review(item,refresh) {
        const rating=Study.select('별점',[5,4,3,2,1].map(x=>[x,'★'.repeat(x)]),item.rating||5);
        const text=el('textarea',{maxlength:400,'aria-label':'리뷰 내용',placeholder:'다른 구매자에게 도움이 될 내용을 적어주세요.'},item.review||'');
        const save=async score=>{
            await api('/templates/orders/'+item.transactionId+'/review','PUT',{rating:score,text:text.value});
            d.close();
            await refresh();
        };
        const d=dialog('구매자 리뷰',row(rating),text,row(button('등록',()=>save(Number(rating.value)),'primary'),
            item.rating&&button('리뷰 삭제',()=>save(0),'danger')));
    }

    function order(item,buyer,refresh) {
        const title=row(el('strong',{},item.title),caption(won(item.price)));
        const time=caption(item.boughtAt.slice(0,16).replace('T',' ')+' · 거래번호 '+item.transactionId);
        const history=button('환불 처리 이력',async()=>{
            const events=await api('/templates/orders/'+item.transactionId+'/refund');
            const labels={REQUEST:'요청',CANCEL:'취소',APPROVE:'승인',DECLINE:'거절'};
            dialog('환불 처리 이력',...events.map(e=>panel(row(el('strong',{},labels[e.action]),
                caption(e.happenedAt.slice(0,16).replace('T',' '))),e.reason)),!events.length&&caption('처리 이력이 없어요.'));
        });
        title.append(history);
        if(item.refundId)return panel(title,time,caption('환불 완료 · 거래번호 '+item.refundId));
        const refund=async(action,account,reason)=>{
            await api('/templates/orders/'+item.transactionId+'/refund','POST',{action,account,reason});
            await refresh();
        };
        const request=()=>{
            const reason=field('환불 사유',{maxlength:200,class:'studio-grow'});
            accountDialog('환불 요청',won(item.price)+' · 승인되면 구매본 이용이 종료돼요',
                number=>refund('REQUEST',number,reason.value),row(reason));
        };
        const pending=item.refundReason;
        return panel(title,time,
            buyer&&row(open('구매본 열기',item.key),button(item.rating?'리뷰 수정':'리뷰 작성',()=>review(item,refresh)),
                !pending&&button('환불 요청',request),item.updateKey&&open('새 버전 보기 · 별도 구매',item.updateKey)),
            pending&&row('환불 요청 · '+pending,buyer?button('요청 취소',()=>refund('CANCEL')):
                row(button('환불 승인',()=>accountDialog('환불 승인',won(item.price)+'을 구매자에게 반환해요',
                    number=>refund('APPROVE',number)),'danger'),
                    button('거절',()=>{
                        const reason=field('거절 사유',{maxlength:200,class:'studio-grow'});
                        const modal=dialog('환불 요청 거절',row(reason),button('거절 확정',async()=>{
                            if(!reason.value.trim())return reason.focus();
                            await refund('DECLINE',null,reason.value);
                            modal.close();
                        },'danger'));
                    }))));
    }

    function dashboard() {
        const today=new Date(Date.now()+32400000).toISOString().slice(0,10);
        const from=field('시작일',{type:'date',value:today.slice(0,8)+'01'});
        const to=field('종료일',{type:'date',value:today});
        const result=el('div');
        async function load(){
            const data=await api('/templates/sales?'+new URLSearchParams({from:from.value,to:to.value}));
            result.replaceChildren(panel(row(el('strong',{},'순판매 '+data.total.sales+'건 · '+won(data.total.revenue)),
                caption('환불 '+won(data.total.refunds))),...data.products.map(x=>row(x.title,caption(x.sales+'건'),won(x.revenue)))));
        }
        return panel(el('h3',{},'결제일 기준 판매 요약'),row(from,to,button('기간 조회',load)),result);
    }

    function locked(doc,key,refresh) {
        return panel(caption('유료 템플릿 · '+doc.seller),el('h2',{},doc.title),el('p',{},doc.preview),
            caption('할 일 '+(doc.tasks||0)+'개 · 메모 '+(doc.noteLines||0)+'줄'+(doc.days?' · 오늘 시작 시 마지막 마감까지 '+doc.days+'일':'')),
            information(doc,key),
            row(doc.refunded?caption('환불한 버전은 다시 구매할 수 없어요.'):
                doc.paused?caption('판매가 일시정지됐어요.'):button(won(doc.price)+' 구매하기',()=>payment('템플릿 구매',doc,false,async data=>{
                await api('/templates/shared/'+key+'/purchase','POST',data);
                await refresh();
            }),'primary'),el('a',{class:'studio-btn',href:'#store'},'스토어')));
    }

    async function show() {
        const search=field('템플릿 이름, 소개, 판매자',{type:'search',maxlength:80,class:'studio-grow'});
        const result=el('div');
        const nav=row();
        let generation=0, query='';
        const labels=['스토어','구매 내역','판매 내역'];
        const find=button('검색',()=>{query=search.value.trim();return load(0,0);});
        const searchBar=row(search,find);
        search.onkeydown=e=>{if (e.key==='Enter'&&!e.isComposing) find.click();};
        async function load(tab,page) {
            const version=++generation;
            const list=await api(tab===0?'/templates/store?'+new URLSearchParams({page,q:query}):
                '/templates/orders?'+new URLSearchParams({page,sales:tab===2}));
            if (version!==generation) return;
            nav.replaceChildren(...labels.map((label,index)=>button(label,()=>load(index,0),index===tab?'primary':'')));
            searchBar.hidden=tab!==0;
            const items=list.map(item=>tab===0?
                el('a',{class:'studio-pick',href:'#templates/'+item.key},caption(item.seller),el('strong',{},item.title),
                    el('span',{},item.preview),caption(item.own?'내 템플릿':item.purchased?'구매 완료':won(item.price))):
                order(item,tab===1,()=>load(tab,page)));
            result.replaceChildren(...(tab===2?[dashboard()]:[]),items.length?el('div',{class:tab===0?'studio-picks':''},items):
                panel(['판매 중인 템플릿이 없어요.','구매한 템플릿이 없어요.','판매 내역이 없어요.'][tab]),
                row(page>0&&button('이전',()=>load(tab,page-1)),list.length===20&&button('다음',()=>load(tab,page+1))));
        }
        const orders=new URLSearchParams(location.search).get('orders');
        await load(orders==='sales'?2:orders==='purchases'?1:0,0);
        return [row(el('h2',{},'템플릿 스토어'),el('a',{href:'#templates',class:'studio-btn'},'내 템플릿 판매하기')),
            caption('모의 계좌로 거래합니다. 구매한 버전은 판매 종료 후에도 사용할 수 있어요.'),nav,searchBar,result];
    }
    window.TemplateStore={sell,locked,show,settlement,information};
})();
