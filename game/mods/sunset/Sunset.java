package sunset;

import com.coolguy4six.blockvalley.Game;
import com.coolguy4six.blockvalley.Mod;

/** Example .bvmod: orange sky and a longer reach. */
public class Sunset implements Mod {
    public void setup(Game game) {
        game.sky = 0xfff29b6b;
        game.reach = 8;
    }
}
