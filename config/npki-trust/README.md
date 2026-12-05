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

## 주의: RootCA 4 도 넣어야 합니다
위 인증서는 2026년 4월부터 쓰는 **새 체계(RootCA 5, RSA 3072)** 입니다. 지금 많이 쓰는 공동인증서는 아직 **KISA RootCA 4** 아래 인증기관(예: yessignCA Class 2·3, signGATE CA5·6 등)이 발급한 것입니다.
RootCA 4 와 그 인증기관 인증서를 이 폴더에 함께 넣기 전에 trust-dir 를 켜면, 기존 인증서가 '공인 인증기관이 발급한 공동인증서가 아닙니다' 로 거절됩니다.
KISA 사이트의 신뢰목록 화면(인증서 내려받기)이 점검 중이라 RootCA 4 는 받지 못했습니다. 점검이 끝나면 같은 사이트 '신뢰목록'에서 받아 이 폴더에 .der 로 넣으세요.

## 켜는 방법
```
haengjeongnuli.npki.trust-dir=C:/haengjeongnuli/config/npki-trust
```
