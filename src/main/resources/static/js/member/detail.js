const upload = document.querySelector("#upload");
const profile = document.querySelector("#profile");

const profileSaveButton = document.getElementById('save');
const profileImage = ImageUpload.singleImage({
    input: upload,
    controls: [profileSaveButton],
    missingMessage: '업로드할 이미지를 다시 선택하여 주십시오.',
    showPreview(url) {
        profile.src = url;
        profileSaveButton.classList.remove('is-hidden');
    },
});
profile.addEventListener('click', () => upload.click());

function fnLoad() {
    return profileImage.load();
}

function fnSave() {
    return profileImage.save(saveProfileImage);
}

async function saveProfileImage(file) {
    try {
        const response = await StudyClient.request('/api/member/detail/action', {
            method: 'PATCH',
            body: ImageUpload.buildFormData([file]),
            credentials: "include",
        });
        const json = await response.json();
        const result = json['result'];

        if (!response.ok || !(result > 0)) {
            alert(json.message || "사진 변경에 실패했습니다");
        } else {
            alert("사진이 변경되었습니다.");
            window.location.reload();
        }
    } catch (error) {
        alert("사진 변경에 실패했습니다");
    }
}
