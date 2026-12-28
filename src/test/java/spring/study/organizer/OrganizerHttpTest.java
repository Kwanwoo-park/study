package spring.study.organizer;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import spring.study.admin.component.DeploymentMetadata;
import spring.study.chat.facade.ChatSendApiFacade;
import spring.study.common.service.JwtManager;
import spring.study.member.entity.Member;
import spring.study.organizer.facade.ReminderApiFacade;
import spring.study.organizer.facade.RoomPlannerApiFacade;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class OrganizerHttpTest {
    final JwtManager session = mock(JwtManager.class);
    final PersonalOrganizer personal = mock(PersonalOrganizer.class);
    final ChatSendApiFacade chat = mock(ChatSendApiFacade.class);
    final ReminderApiFacade reminders = mock(ReminderApiFacade.class);
    final Member owner = mock(Member.class);
    MockMvc mvc;

    @BeforeEach
    void setup() {
        OrganizerController controller = new OrganizerController(session, personal,
                mock(RoomPlannerApiFacade.class), reminders, chat,
                mock(CalendarService.class), mock(DeploymentMetadata.class));
        mvc = MockMvcBuilders.standaloneSetup(controller).build();
    }

    @Test
    void legacyBookmarksLandInTheMatchingWorkspaceSection() throws Exception {
        mvc.perform(get("/organizer")).andExpect(status().isUnauthorized());
        when(session.getLoginMember()).thenReturn(owner);
        mvc.perform(get("/organizer")).andExpect(redirectedUrl("/studio#month"));
        mvc.perform(get("/organizer").param("tab", "calendar").param("date", "2028-02-29"))
                .andExpect(redirectedUrl("/studio?date=2028-02-29#month"));
        for (String tab : java.util.List.of("folders", "trash", "quiet", "reports")) {
            mvc.perform(get("/organizer").param("tab", tab)).andExpect(redirectedUrl("/studio#" + tab));
        }
        mvc.perform(get("/organizer").param("tab", "rooms")).andExpect(redirectedUrl("/studio#chat"));
        mvc.perform(get("/organizer").param("tab", "rooms").param("room", "a&b#1").param("embedded", "1"))
                .andExpect(redirectedUrl("/studio?room=a%26b%231&embedded=1#chat"));
        mvc.perform(get("/organizer").param("tab", "ops").param("room", "ignored"))
                .andExpect(redirectedUrl("/studio#month"));
        verifyNoInteractions(personal, chat, reminders);
    }

    @Test
    void onlyTheAuthenticatedPrincipalCanReadPrivateData() throws Exception {
        mvc.perform(get("/api/organizer")).andExpect(status().isUnauthorized());
        verifyNoInteractions(personal, chat, reminders);
        when(session.getLoginMember()).thenReturn(owner);
        mvc.perform(get("/api/organizer").param("viewer.id", "99").param("viewer.role", "ADMIN"))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"));
        verify(personal).summary(same(owner));
        verifyNoInteractions(owner);
    }

    @Test
    void actionRequiresApplicationHeaderAndCarriesTheLoggedInUser() throws Exception {
        when(session.getLoginMember()).thenReturn(owner);
        String path = "/api/organizer/notifications/12";
        String body = "{\"action\":\"HOUR\",\"key\":\"my-key\"}";
        mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());
        verifyNoInteractions(personal, chat, reminders);
        mvc.perform(post(path).header("X-Study-Action", "1").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk());
        verify(reminders).respond(owner, 12L, "HOUR");
        verifyNoInteractions(chat);
    }

    @Test
    void replyUsesChatAndDoesNotApplyAReminder() throws Exception {
        when(session.getLoginMember()).thenReturn(owner);
        mvc.perform(post("/api/organizer/notifications/12").header("X-Study-Action", "1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"REPLY\",\"key\":\"my-key\",\"text\":\"네\"}"))
                .andExpect(status().isOk());
        verify(chat).replyToNotification(owner, 12L, "my-key", "네");
        verifyNoInteractions(reminders);
    }
}
