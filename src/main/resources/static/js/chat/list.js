(() => {
    const filter = document.getElementById('room-filter');
    const rows = document.querySelectorAll('[data-room-code]');
    const message = document.querySelector('.directory-empty p');

    function filterByParticipant() {
        const query = filter.value.trim().toLocaleLowerCase();
        for (const row of rows) {
            const name = row.querySelector('.chatname').textContent.toLocaleLowerCase();
            // The organizer owns the hidden state of archived conversations.
            row.classList.toggle('filtered-out', !name.includes(query));
        }
        message.textContent = query ? '검색 결과가 없어요.' : '표시할 채팅방이 없어요.';
    }

    filter.addEventListener('input', filterByParticipant);
    window.addEventListener('pageshow', filterByParticipant);
})();
