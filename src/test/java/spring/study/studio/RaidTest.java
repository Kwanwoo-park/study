package spring.study.studio;

import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import spring.study.studio.roof.Raid;
import static org.assertj.core.api.Assertions.*;

class RaidTest {
    @Test void participantsShareDamageButCannotRepeatTurnsOrCollectTwice() {
        Raid raid = new Raid();
        long start=1000;
        Raid.View first = raid.status(1,1,null,start);
        String id=first.id();
        assertThatThrownBy(()->raid.act(1,1,id,1,"bolt",start)).isInstanceOf(ResponseStatusException.class);
        raid.act(1,1,id,1,"strike",start);
        assertThatThrownBy(()->raid.act(1,1,id,1,"strike",start)).isInstanceOf(ResponseStatusException.class);
        raid.act(2,2,id,1,"bolt",start);
        Raid.View second = raid.status(2,2,null,start+8001);
        assertThat(second.health()).isEqualTo(178);
        assertThat(second.team()).isEqualTo(106);
        long now=start+8001;
        for(int turn=2;turn<=4;turn++) {
            raid.act(1,1,id,turn,"strike",now);
            raid.act(2,2,id,turn,"bolt",now);
            now+=8001;
        }
        assertThat(raid.status(1,1,null,now).eligible()).isTrue();
        assertThat(raid.status(2,2,id,now).eligible()).isFalse();
        assertThat(raid.status(3,2,null,now).eligible()).isFalse();
        assertThat(raid.status(1,1,null,now+60000).id()).isNotEqualTo(id);
    }
}
