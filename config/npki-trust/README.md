# 공동인증서 인증기관 인증서 (신뢰 폴더)

`haengjeongnuli.npki.trust-dir` 에 이 폴더를 지정하면, 전자민원에서 쓰는 공동인증서가 아래 인증기관이 발급한 것인지 확인합니다.

- 출처: KISA 전자서명인증관리센터(https://rootca.kisa.or.kr) 공지 「공동인증서 보안강도 상향 인증서 배포」(2026-04-27) 첨부 `보안강도 상향 인증서_261022.zip` 의 「1. 정식 인증서(RootCA 5)」
- 받은 날: 2026-12-05. 다섯 인증기관 인증서가 모두 KISA RootCA 5 의 서명으로 확인됨 (openssl verify OK)
- 실시간 유효성 확인(OCSP)·시점확인(TSA)용 인증서는 넣지 않았습니다. 신뢰 기준으로 두면 그 키로 서명한 인증서까지 통과되기 때문입니다.

| 파일 | 이름 | SHA-256 지문 |
|---|---|---|
| CrossCertCA5.der | CrossCertCA5 | C0:CA:B6:34:56:15:17:FD:69:28:36:14:D7:F3:08:0A:7F:E4:19:93:07:30:2C:F5:35:5D:08:BC:56:45:DF:03 |
| KISA_RootCA_5.der | KISA RootCA 5 | CE:83:CE:D8:C6:ED:E9:4E:DB:AD:C4:EA:E1:D9:E8:53:94:1A:E8:A2:31:0F:79:5E:05:4E:7B:CA:DB:D2:27:13 |
| SignKorea_CA5.der | SignKorea CA5 | EC:83:3D:16:8E:2C:03:95:DF:3F:12:8C:FA:77:AA:51:E5:0F:72:37:9A:A4:3A:F6:AF:F9:74:00:BE:C7:60:B2 |
| TradeSignCA5.der | TradeSignCA5 | 0C:2B:4B:12:15:40:C0:A4:3B:16:1C:62:BB:3A:0D:D4:87:7C:5F:DC:41:F7:4A:B4:0A:2F:60:F7:47:57:99:F3 |
| signGATE_CA7.der | signGATE CA7 | 76:0F:B5:F7:4B:51:E8:A4:C8:A7:BD:F6:58:3B:E2:10:67:00:40:43:B0:E0:04:4B:AD:D7:04:7D:66:86:D9:04 |
| yessignCA_Class_4.der | yessignCA Class 4 | 1F:E7:5C:C6:57:B7:B3:57:1F:15:6B:CC:F6:51:C4:77:4C:80:C6:24:22:CE:60:AD:EA:B2:31:63:F0:28:EC:51 |

## RootCA 4 (지금 쓰이는 인증서) 는 운영 서버가 자동으로 받습니다
지금 많이 쓰는 공동인증서는 **KISA RootCA 4** 아래 인증기관(예: yessignCA Class 2·3, signGATE CA5·6 등)이 발급했습니다.
KISA 누리집의 신뢰목록이 점검 중이라 파일로 받을 수 없어, 행정누리가 시작할 때 이 폴더에 RootCA 4 가 없으면
다섯 공인 인증기관 디렉터리(LDAP 389: ldap.signgate.com, ds.yessign.or.kr, dir.signkorea.com, dir.crosscert.com, ldap.tradesign.net)에서 받아
`KISA_RootCA_4.der` 로 저장합니다.

- LDAP 은 암호화되지 않으므로 공개된 SHA-256 지문 `A002FF556C601863B08B9AA33A8E6666E97E72BBE552F66EB9F2395C68C7BC98` 과 같을 때만 저장합니다(자체 서명도 확인). 끄려면 `haengjeongnuli.npki.fetch-root4=false`.
- 인증기관 인증서(CA4 세대 등)는 폴더에 없어도, 사용자 인증서에 적힌 발급기관 주소(AIA)에서 받아 서명을 확인한 뒤 최상위인증기관까지 검증합니다.
- **켠 뒤 로그에서 `KISA RootCA 4 를 ... 저장했습니다` 를 확인하세요.** `받지 못했습니다` 경고가 나오면 서버에서 위 주소의 389 포트로 나갈 수 없는 것이므로,
  방화벽을 열거나 RootCA 4 파일을 직접 이 폴더에 넣을 때까지 trust-dir 를 다시 비워 두세요(기존 인증서가 거절됩니다).

## 켜는 방법
start-all·update-all 에 `-NpkiTrust` 를 붙여 한 번 켜면 됩니다. RootCA 4 를 받아 이 폴더에 저장하면 다음부터는 옵션 없이도 저절로 켜집니다.
```
C:\haengjeongnuli\scripts\update-all.bat -NpkiTrust
```
직접 실행할 때는 `haengjeongnuli.npki.trust-dir`(환경변수 `HAENGJEONGNULI_NPKI_TRUST_DIR`)에 이 폴더를 지정합니다.
