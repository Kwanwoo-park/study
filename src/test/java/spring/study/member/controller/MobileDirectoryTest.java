package spring.study.member.controller;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import spring.study.admin.controller.AdminApiController;
import spring.study.admin.facade.AdminFacade;
import spring.study.chat.controller.ChatViewController;
import spring.study.chat.dto.AdminChatRoom;
import spring.study.chat.facade.ChatPageFacade;
import spring.study.chat.service.ChatRoomService;
import spring.study.common.facade.CommonFacade;
import spring.study.common.service.JwtManager;
import spring.study.jwt.controller.MobileAuthController;
import spring.study.jwt.facade.MobileAuthFacade;
import spring.study.member.dto.MobileCapabilities;
import spring.study.common.component.DailyQuotes;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;

import java.util.List;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ExtendWith(MockitoExtension.class)
class MobileDirectoryTest {
    @Mock private JwtManager auth;
    @Mock private ChatRoomService rooms;
    @InjectMocks private AdminFacade admin;
    @InjectMocks private ChatPageFacade chatPage;
    @InjectMocks private MobileAuthFacade mobileAuth;
    private MockMvc mvc;

    @BeforeEach
    void setUp() throws Exception {
        var common = new CommonFacade();
        mvc = MockMvcBuilders.standaloneSetup(
                new AdminApiController(auth, common, admin, null, null, null, null, null),
                new ChatViewController(chatPage), new MobileAuthController(mobileAuth, auth),
                new MobileReadController(auth, common, null, null, null, new DailyQuotes())).build();
    }

    @Test
    void guestAndMemberRejectionsPreserveTheLogoutPolicyOfEachAdminRoute() throws Exception {
        String online = "/api/admin/member/online";
        mvc.perform(get(online)).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("유효하지 않은 세션"));
        when(auth.getLoginMember(any())).thenReturn(Member.builder().role(Role.USER).build());
        mvc.perform(get("/api/admin/system/processes")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("잘못된 접근입니다"));
        mvc.perform(get("/api/admin/chat/rooms")).andExpect(status().isForbidden());
        verify(auth, never()).logout(any());

        mvc.perform(get(online)).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("잘못된 접근입니다"));
        verify(auth).logout(any());
    }

    @Test
    void onlyAdminsGetTheDirectoryAndTheWebViewUsesTheSameRows() throws Exception {
        String path = "/api/admin/chat/rooms";
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        when(auth.getLoginMember(any())).thenReturn(Member.builder().role(Role.USER).build());
        mvc.perform(get(path)).andExpect(status().isForbidden());
        verifyNoInteractions(rooms);

        when(auth.getLoginMember(any())).thenReturn(Member.builder().role(Role.ADMIN).build());
        var list = List.of(new AdminChatRoom("new", "최근 방", 3L), new AdminChatRoom("old", "이전 방", 2L));
        when(rooms.adminRooms()).thenReturn(list);
        mvc.perform(get(path)).andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.rooms.length()").value(2))
                .andExpect(jsonPath("$.rooms[0].roomId").value("new"))
                .andExpect(jsonPath("$.rooms[0].name").value("최근 방"))
                .andExpect(jsonPath("$.rooms[0].participantCount").value(3))
                .andExpect(jsonPath("$.rooms[0].length()").value(3))
                .andExpect(jsonPath("$.rooms[1].roomId").value("old"));
        mvc.perform(get("/chat/chatList")).andExpect(view().name("chat/adminChatList"))
                .andExpect(model().attribute("roomList", list));
        verify(rooms, times(2)).adminRooms();
    }

    @Test
    void membersGetOnlyTodaysQuote() throws Exception {
        String path = "/api/mobile/daily-quote";
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        when(auth.getLoginMember(any())).thenReturn(Member.builder().role(Role.USER).build());
        mvc.perform(get(path)).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.text").isNotEmpty())
                .andExpect(jsonPath("$.author").isNotEmpty())
                .andExpect(jsonPath("$.url").isString())
                .andExpect(jsonPath("$.source").isString())
                .andExpect(jsonPath("$.paraphrased").isBoolean())
                .andExpect(jsonPath("$.date").isString())
                .andExpect(jsonPath("$.nextChangeAt").isNumber());
    }

    @Test
    void featureListIsPublicCacheableAndAvailableAlongsideTheSignedInMember() throws Exception {
        var features = contains(MobileCapabilities.CURRENT.features().toArray(String[]::new));
        mvc.perform(get("/api/mobile/capabilities")).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", containsString("max-age=300")))
                .andExpect(jsonPath("$.features").value(features)).andExpect(jsonPath("$.email").doesNotExist());
        mvc.perform(get("/api/mobile/auth/me")).andExpect(status().isUnauthorized());
        when(auth.getLoginMember(any())).thenReturn(Member.builder().email("member@example.test").role(Role.USER).build());
        mvc.perform(get("/api/mobile/auth/me")).andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("member@example.test"))
                .andExpect(jsonPath("$.features").value(features));
    }
}
