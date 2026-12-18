(async () => {
    const panel=document.getElementById('weekly-focus');
    const rows=panel.querySelector('[aria-live]');
    try {
        const response=await fetch('/api/studio/focus/week?weeksAgo='+Number(panel.dataset.weeks),{cache:'no-store'});
        if(!response.ok) throw Error();
        const entries=await response.json();
        rows.textContent='총 '+entries.reduce((sum,e)=>sum+e.minutes,0)+'분';
        for(const entry of entries) {
            const line=document.createElement('p');
            const kind={TASK:'그룹',TODO:'개인'}[entry.kind];
            const label=kind ? kind+' · '+(entry.title||'더 이상 볼 수 없는 항목') : '자유 집중';
            line.textContent=label+' · '+entry.minutes+'분';
            rows.append(line);
        }
    } catch {rows.textContent='집중 기록을 불러오지 못했습니다.';}
})();
