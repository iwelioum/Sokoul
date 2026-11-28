# Design

`Cidr` parses literals only (no DNS). `AccessGate.isAllowedLocal(address, lan, subnets)`: loopback always; with
`lan`, a declared list wins over the private-range default. Cloudflare-relayed calls never take this path (they carry
`Cf-*` headers and need an assertion).

`ServerConfig.lanUrl` is `lan.url` when set, else `http://<first private IPv4 of this PC inside lan.subnets>:<port>`,
and null when `lan` is off. The 403 `remote_video_off` body carries it as `homeUrl`; the web client shows it only
when it is a plain `http://<IPv4>:<port>`.
