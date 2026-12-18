package top.niunaijun.blackbox.proxy;

import android.net.VpnService;

/**
 * Mi Parallel 1.12: the host-side VpnService component a VPN app inside the space establishes its tunnel under.
 * The system only accepts a VpnConfig whose "user" is a VpnService of the calling package (Mi Parallel), and it binds
 * that component while the tunnel is up; {@link top.niunaijun.blackbox.fake.service.VpnCommonProxy} points guest
 * configs here. The guest app itself reads/writes the tunnel fd it got from establish().
 *
 * The upstream "VPN network mode" (this service starting itself, adding a 0.0.0.0/0 route and never forwarding a
 * packet, i.e. a black hole when turned on) was removed in 1.12: it was dead code with no packet loop.
 */
public class ProxyVpnService extends VpnService {
}
