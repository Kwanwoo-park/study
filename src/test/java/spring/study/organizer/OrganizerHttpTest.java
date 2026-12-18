package spring.study.organizer;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import spring.study.admin.component.DeploymentMetadata;
import spring.study.chat.facade.ChatSendFacade;
import spring.study.common.service.JwtManager;
import spring.study.member.entity.Member;
import spring.study.organizer.facade.ReminderFacade;
import spring.study.organizer.facade.RoomPlannerFacade;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class OrganizerHttpTest {
    final JwtManager session = mock(JwtManager.class);
    final PersonalOrganizer personal = mock(PersonalOrganizer.class);
    final ChatSendFacade chat = mock(ChatSendFacade.class);
    final ReminderFacade reminders = mock(ReminderFacade.class);
    final Member owner = mock(Member.class);
    MockMvc mvc;

    @BeforeEach
    void setup() {
        var controller = new OrganizerController(session, personal, mock(RoomPlannerFacade.class), reminders, chat,
                mock(CalendarService.class), mock(DeploymentMetadata.class));
        mvc = MockMvcBuilders.standaloneSetup(controller).build();
    }

    @Test
    void onlyTheAuthenticatedPrincipalCanReadPrivateData() throws Exception {
        mvc.perform(get("/api/organizer")).andExpect(status().isUnauthorized());
        verifyNoInteractions(personal, chat, reminders);
        when(session.getLoginMember(any())).thenReturn(owner);
        mvc.perform(get("/api/organizer").param("viewer.id", "99").param("viewer.role", "ADMIN"))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"));
        verify(personal).summary(same(owner));
        verifyNoInteractions(owner);
    }

    @Test
    void actionRequiresApplicationHeaderAndCarriesTheLoggedInUser() throws Exception {
        when(session.getLoginMember(any())).thenReturn(owner);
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
        when(session.getLoginMember(any())).thenReturn(owner);
        mvc.perform(post("/api/organizer/notifications/12").header("X-Study-Action", "1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"REPLY\",\"key\":\"my-key\",\"text\":\"네\"}"))
                .andExpect(status().isOk());
        verify(chat).replyToNotification(owner, 12L, "my-key", "네");
        verifyNoInteractions(reminders);
    }
}
