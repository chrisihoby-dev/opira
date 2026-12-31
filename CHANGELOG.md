# Changelog

## [2.3.1](https://github.com/chrisihoby-dev/opira/compare/v2.3.0...v2.3.1) (2026-12-31)


### Bug Fixes

* **book-core:** count a refused book each time it is read ([8897411](https://github.com/chrisihoby-dev/opira/commit/88974112b194e59432c74f56cce35812d0131a59))
* **scraper:** keep a running collection when another scraper recovers it ([d30e0f6](https://github.com/chrisihoby-dev/opira/commit/d30e0f698fd4e0492536eb8333103b3b8d122399))
* **scraper:** let several scrapers start together on an empty database ([54e90e4](https://github.com/chrisihoby-dev/opira/commit/54e90e4350439e19244df61e0632f212a17697db))


### Documentation

* **site:** say what three scrapers and more searches showed ([b0f93c2](https://github.com/chrisihoby-dev/opira/commit/b0f93c2e245bc0c3e208f3aa13fec10e8e5e5b86))

## [2.3.0](https://github.com/chrisihoby-dev/opira/compare/v2.2.0...v2.3.0) (2026-12-30)


### Features

* **mobile:** a home screen that starts with the search and real books ([4068ff3](https://github.com/chrisihoby-dev/opira/commit/4068ff302ad9904ca48d2ebfc79becdd1d72bbda))
* **ui:** dark theme for the web app, and phone bars that follow the app's theme ([cbc2b05](https://github.com/chrisihoby-dev/opira/commit/cbc2b05e5f4829c58e80976ba92ebfdbe81b52de))
* **ui:** keyboard, touch and screen reader access on both apps ([b9adc95](https://github.com/chrisihoby-dev/opira/commit/b9adc95a5a4da7f4f606d2e3d7c29d4ec126fad2))
* **ui:** one colour table for the web app and the mobile app ([53a139e](https://github.com/chrisihoby-dev/opira/commit/53a139e2a3dd3815815917e290c8d31bdc036bad))
* **ui:** one logo for the site, the web app and the mobile app ([6abe1cf](https://github.com/chrisihoby-dev/opira/commit/6abe1cfacd4ebe7621df7b5194657e128c6ff4aa))
* **ui:** replace the logo with the folded page ([082ca9b](https://github.com/chrisihoby-dev/opira/commit/082ca9b45d332a1bc3c5367ffa781068f72aa064))
* **ui:** the same book card on the web app and the mobile app ([2bc8352](https://github.com/chrisihoby-dev/opira/commit/2bc835278bcf6cca4d7e72ead93e6bb41e343da5))
* **ui:** the same book page on the web app and the mobile app ([e93e911](https://github.com/chrisihoby-dev/opira/commit/e93e9112fa08e53aad7bac427bbd9262445d9295))
* **ui:** the same sign-in and sign-up pages on both apps ([58a8077](https://github.com/chrisihoby-dev/opira/commit/58a8077187324fbb291c2a716558a833614bfb4c))
* **web:** a home page that starts with the search and real books ([05dfacd](https://github.com/chrisihoby-dev/opira/commit/05dfacd8d2d4b075799d73594bcabfea8d3c1535))


### Bug Fixes

* **book-api:** return a user's roles when answering for one user ([d027a4b](https://github.com/chrisihoby-dev/opira/commit/d027a4bae882e3b6bc9d256b95b9b3d2113f8f6b))
* **mobile:** recognise a book that is no longer in the catalog ([8d9909b](https://github.com/chrisihoby-dev/opira/commit/8d9909bb948ff576e58174ac7f1c42e83867a6c9))
* **mobile:** remove the favourite button, which saved nothing ([5ebc6b2](https://github.com/chrisihoby-dev/opira/commit/5ebc6b24f5471e96480791720cbbbed45f0bca50))
* **mobile:** say when the search gets no answer, and date the notifications ([a02c519](https://github.com/chrisihoby-dev/opira/commit/a02c5199d56e25d1ac14ccf0a998339b444df9fe))
* **mobile:** show the profile picture ([f551d8e](https://github.com/chrisihoby-dev/opira/commit/f551d8ebfcd2c67e85a6ff25af5b647b135208d0))
* **mobile:** skip no book after a failed page, and show the session's role ([2366c26](https://github.com/chrisihoby-dev/opira/commit/2366c26079e5f49333bd094a6eb3549f5a88bced))
* **mobile:** the password field no longer loses characters typed fast ([81fad8d](https://github.com/chrisihoby-dev/opira/commit/81fad8d30131fc6696e13536ca8ecfad89fc5081))
* **web:** keep the phone header on one line ([e6952f5](https://github.com/chrisihoby-dev/opira/commit/e6952f55cf66daab462008712b3406c868dbfd85))
* **web:** lay out the admin pages, on phones too ([35be3e9](https://github.com/chrisihoby-dev/opira/commit/35be3e9e8830e37458c3b2a88d689ba121b39d54))
* **web:** load the book when its form is opened directly ([66378e3](https://github.com/chrisihoby-dev/opira/commit/66378e3ec2de2b5410a5cedf2532134dc561b388))
* **web:** repair the Contact and How it works links, and the profile page ([94088e7](https://github.com/chrisihoby-dev/opira/commit/94088e7437de7d1e292c30295bcb77b952679fdd))
* **web:** say when a list could not be loaded, and show one's own role ([2be9073](https://github.com/chrisihoby-dev/opira/commit/2be9073086f42b968de3f38111d2403e57daa757))
* **web:** show the collection history in Safari too ([4526c65](https://github.com/chrisihoby-dev/opira/commit/4526c650d32865b5125072cb3c92bc61a8c4fe6d))


### Continuous Integration

* check that the site's code examples match the code ([b024887](https://github.com/chrisihoby-dev/opira/commit/b024887ab02c0f6bf4c7aa1129cadf5e7de28afe))


### Documentation

* **site:** show a real collection in Home's diagram, and the logo when shared ([2b64e2f](https://github.com/chrisihoby-dev/opira/commit/2b64e2f3aeac1e87d9809ed6f45ed259107d40a4))
* **site:** show both apps and the triage list ([d3df13f](https://github.com/chrisihoby-dev/opira/commit/d3df13f05343ff69f77f73a723891ce6026d5127))

## [2.2.0](https://github.com/chrisihoby-dev/opira/compare/v2.1.11...v2.2.0) (2026-12-29)


### Features

* **stack:** let one setting choose the mail server ([2e2c886](https://github.com/chrisihoby-dev/opira/commit/2e2c8864fbc8853a699a469e5d52817a72df6fe4))
* **stack:** say where the confirmation mails are ([fcfc853](https://github.com/chrisihoby-dev/opira/commit/fcfc8538e59b51bd88cc77a1b25ff41029b4789e))


### Bug Fixes

* log the right year in the last days of December ([e1d36e0](https://github.com/chrisihoby-dev/opira/commit/e1d36e010ec29c0ae20853f03d8132c6b257038d))
* **mobile:** say where the confirmation mails are ([650664e](https://github.com/chrisihoby-dev/opira/commit/650664ec48b1031ad44cd29794927fe4b6284585))
* **user:** keep the name and picture a Google user chose ([55fcd91](https://github.com/chrisihoby-dev/opira/commit/55fcd91f68f4ef026e8ef05afdc147dcca0f6733))


### Refactoring

* **book:** give each step of the API engine only the ports it uses ([0012af7](https://github.com/chrisihoby-dev/opira/commit/0012af7810441cd2d663dd7b585fd22b29390344))
* **book:** give each step of the scraping engine only the ports it uses ([031e58f](https://github.com/chrisihoby-dev/opira/commit/031e58f296de654c18661f562a936e113b229da5))
* **book:** give three session functions only the ports they use ([41dc5db](https://github.com/chrisihoby-dev/opira/commit/41dc5db90920d90618efb9ea381757a3d8e4c687))
* **book:** move the collection repositories out of the domain ([ea30d33](https://github.com/chrisihoby-dev/opira/commit/ea30d333bd6f34e7004c4fb732b469d410f92355))
* give each port a name of its own ([67c4f69](https://github.com/chrisihoby-dev/opira/commit/67c4f69742e4cfac0b4949042c81c07faefb8fbb))
* remove three leftovers around the ports ([36c120d](https://github.com/chrisihoby-dev/opira/commit/36c120d7cf2670a0f4bdf74988905192f9f6fdc2))
* **user:** give signup the port that saves a user directly ([6101876](https://github.com/chrisihoby-dev/opira/commit/6101876bda56950625c22c1121743427d8887c55))
* **user:** give the profile update and notifications only the ports they use ([b186b8d](https://github.com/chrisihoby-dev/opira/commit/b186b8d8042d04598990a8cbc0d7b4e3a6bf813b))
* **user:** move the push token rule into the domain ([a04bc0a](https://github.com/chrisihoby-dev/opira/commit/a04bc0aab764c4cd71c8e26b5fd237ccc379ce58))
* **user:** write saving the notification settings as a function ([7ffc108](https://github.com/chrisihoby-dev/opira/commit/7ffc108d1fd6d3dd331452e31e18276a3af4bc18))


### Build

* **deps:** update Koog to 1.5.0 ([0435c5c](https://github.com/chrisihoby-dev/opira/commit/0435c5c4c306b8462c31324cc114940ef5bc0c62))


### Documentation

* **site:** correct the rules at the edges and the exercises' date ([4cc18c9](https://github.com/chrisihoby-dev/opira/commit/4cc18c9aee60671826dbb7735b5887574769c283))
* **site:** say that protecting the business rules comes first ([8900b33](https://github.com/chrisihoby-dev/opira/commit/8900b333eabf9ede1abb9f21e0d4f758a9f2710a))
* **site:** say which rules stay outside the domain ([11af0b7](https://github.com/chrisihoby-dev/opira/commit/11af0b7d17ada62c1a666de5e2975adf01588529))
* **site:** show that each step receives only the ports it uses ([71f86a0](https://github.com/chrisihoby-dev/opira/commit/71f86a0109bbdd57365625698b906b9e7b700b61))

## [2.1.11](https://github.com/chrisihoby-dev/opira/compare/v2.1.10...v2.1.11) (2026-12-24)


### Documentation

* **site:** let Google Search Console verify the site ([1abd017](https://github.com/chrisihoby-dev/opira/commit/1abd0175a6e725cccb2dfca3892bc911a914137c))

## [2.1.10](https://github.com/chrisihoby-dev/opira/compare/v2.1.9...v2.1.10) (2026-12-24)


### Continuous Integration

* **site:** check that the English and French pages stay in step ([1acd18a](https://github.com/chrisihoby-dev/opira/commit/1acd18ad47cdf774bdf27a48b0db431bed28ace9))


### Documentation

* **site:** add the French version and show it to French browsers ([2ba5a57](https://github.com/chrisihoby-dev/opira/commit/2ba5a57e7c12c590006d903dd8555e9a894c310b))
* **site:** correct claims about ports, typed errors and exercise times ([62f1230](https://github.com/chrisihoby-dev/opira/commit/62f123056dc19d5e9618b45ca1d6f9203b3f6701))
* **site:** name hexagonal architecture and help search engines read the site ([0b798fc](https://github.com/chrisihoby-dev/opira/commit/0b798fc8c7c17169e2b38fa35c76c04c2ca04491))
* **site:** set the language link apart in the header ([3b357c8](https://github.com/chrisihoby-dev/opira/commit/3b357c8bf55ee26c8e924b260294e3caf671bd00))

## [2.1.9](https://github.com/chrisihoby-dev/opira/compare/v2.1.8...v2.1.9) (2026-12-24)


### Documentation

* **site:** show a use case's signature on Home and use neutral wording ([07df844](https://github.com/chrisihoby-dev/opira/commit/07df844e7eb66907e433b2782721559d4c1c8a98))

## [2.1.8](https://github.com/chrisihoby-dev/opira/compare/v2.1.7...v2.1.8) (2026-12-23)


### Documentation

* **site:** show how Opira mixes functional and object-oriented code ([08b8f93](https://github.com/chrisihoby-dev/opira/commit/08b8f939d87f0b75f1486ff7fb46a4f1aa6cf52a))
* **site:** show how Opira mixes functional and object-oriented code ([b3e8042](https://github.com/chrisihoby-dev/opira/commit/b3e8042a1ae60a5dd8898e2deac01ea26e18791e))

## [2.1.7](https://github.com/chrisihoby-dev/opira/compare/v2.1.6...v2.1.7) (2026-12-23)


### Bug Fixes

* **auth:** open an account only once its email is confirmed ([70956b5](https://github.com/chrisihoby-dev/opira/commit/70956b551a7891ab25848f2c55af4d200e75c397))
* **auth:** show a confirmed email as verified ([a916cb8](https://github.com/chrisihoby-dev/opira/commit/a916cb86e57628f13dd3d0dc88d6689c3ad5b7dd))
* **auth:** warn when confirmation mails cannot be sent ([de8a5be](https://github.com/chrisihoby-dev/opira/commit/de8a5be58d8511db9c2b7073ac8a6714c14b1528))
* close the account, upload, log and collection flaws found by an outside review ([e249b1f](https://github.com/chrisihoby-dev/opira/commit/e249b1fca29c55593117a1d8ac13bb1543758d7d))
* **collection:** refuse a batch whose books could not be saved ([e62e734](https://github.com/chrisihoby-dev/opira/commit/e62e734e211eec42def0738957f0dcdb13366ca1))
* **collection:** stop losing books and run one worker per session ([477f943](https://github.com/chrisihoby-dev/opira/commit/477f9438e5c7659762d2f9e13de920ccf21ab670))
* **mobile:** allow plain HTTP in the debug build only ([67f5559](https://github.com/chrisihoby-dev/opira/commit/67f55590375c9047ee6956af40489b3da5fd1a71))
* **mobile:** bring the Google sign-in back with a one-time code ([2d3c225](https://github.com/chrisihoby-dev/opira/commit/2d3c2250a9047fde05c4848a4c268ce3bd7f6329))
* **mobile:** keep session tokens out of the phone's log ([7565808](https://github.com/chrisihoby-dev/opira/commit/7565808e9e7a843f18cac2423bc175df4c562cd5))
* **security:** accept only raster images as uploads and block inline scripts ([203ff0d](https://github.com/chrisihoby-dev/opira/commit/203ff0d4be26e4d4d745ac8be3b722de3efc08a5))
* **security:** keep database errors out of the answers ([6e58c8f](https://github.com/chrisihoby-dev/opira/commit/6e58c8f1b1cb2c56b04b73b1e7215ba56566c306))
* **security:** keep tokens and keys out of the logs and limit sign-in attempts ([314bd94](https://github.com/chrisihoby-dev/opira/commit/314bd943e9e962694a86451e76fa716721bbb3b7))
* **security:** limit sign-ups and account checks on port 8083 too ([0471b04](https://github.com/chrisihoby-dev/opira/commit/0471b04accf97be2e0a96cd140de0ff728cac613))
* **stack:** accept the web app's own address and update packages ([191ebc1](https://github.com/chrisihoby-dev/opira/commit/191ebc1bd660928fcb52c762c3fdffe8b21fefd1))
* **stack:** make the hourly mail limit a setting ([2cb32a1](https://github.com/chrisihoby-dev/opira/commit/2cb32a1602cfc2d0b70e8a72ac1b7a7215ea0d85))
* **web:** show every refusal on the edit profile page ([a5d38fb](https://github.com/chrisihoby-dev/opira/commit/a5d38fb32bee981555ba154250a6954706a88912))


### Documentation

* **site:** link the lease paragraph to SessionWorker.kt ([df94702](https://github.com/chrisihoby-dev/opira/commit/df94702b7c67e088a7e7cc7fa1c703eda688e182))
* **site:** show the SSO signup as it is wired now ([71b043c](https://github.com/chrisihoby-dev/opira/commit/71b043c892d27bdad589f643cfdbc3efa6ee452f))

## [2.1.6](https://github.com/chrisihoby-dev/opira/compare/v2.1.5...v2.1.6) (2026-12-22)


### Bug Fixes

* **mobile:** keep the notification stream open between server pings ([c948995](https://github.com/chrisihoby-dev/opira/commit/c948995191c68e85217f9519c32c1011f82b382b))


### Build

* **deps:** upgrade Ktor, Kotest, kotlinx-datetime, Detekt and five others ([aa378b9](https://github.com/chrisihoby-dev/opira/commit/aa378b99513451544dc3b16d7db50678082772f3))
* **deps:** upgrade nine dependencies, and keep the mobile notification stream open ([202846c](https://github.com/chrisihoby-dev/opira/commit/202846cedfd5a46d5376d445c343d40a4e0c8aff))
* **docker:** keep the Google client secret out of the build context ([d230606](https://github.com/chrisihoby-dev/opira/commit/d230606a81d7eaca01f5f336a102369e07fbceee))

## [2.1.5](https://github.com/chrisihoby-dev/opira/compare/v2.1.4...v2.1.5) (2026-12-22)


### Documentation

* explain the optional integrations in the README ([32787e3](https://github.com/chrisihoby-dev/opira/commit/32787e35ab6dda548e95b81e7bd2d19831b0838f))
* **site:** give the site a green-to-blue terminal look, fix phones and print ([27d9a74](https://github.com/chrisihoby-dev/opira/commit/27d9a74a8e98c5d6735fbabecc5bf5866b5d60e2))
* **site:** green-to-blue terminal look, phone and print fixes, and the README's optional integrations ([623d29a](https://github.com/chrisihoby-dev/opira/commit/623d29ae8ae9561fd8b4f6dadc36fc03340e1c6a))

## [2.1.4](https://github.com/chrisihoby-dev/opira/compare/v2.1.3...v2.1.4) (2026-12-22)


### Bug Fixes

* **android:** offer Google sign-in only when GOOGLE_SIGN_IN=true ([49b8668](https://github.com/chrisihoby-dev/opira/commit/49b86689e269b8a6ae1fd46520e9a06052fedc1d))
* **auth:** Google only where it works, no Apple button, and SSO users kept in step with the auth server ([5299f8c](https://github.com/chrisihoby-dev/opira/commit/5299f8c613fbd6d36175f66e85aa0f6204bd8364))
* **auth:** offer Google on sign-up only when it is on, and remove the Apple button ([6786b3a](https://github.com/chrisihoby-dev/opira/commit/6786b3aeb747467c72113a97b2eef1d3743c4ade))
* **auth:** store each SSO event in one atomic step, and take the verified email from the auth server ([186bd00](https://github.com/chrisihoby-dev/opira/commit/186bd00b62d700ba84376922db7d5d938e1eded9))
* **security:** no default for the secrets that check requests, and test helpers out of the apps' runtime ([a433a8c](https://github.com/chrisihoby-dev/opira/commit/a433a8c7886c7df8a535e4c5026e7df26aee60a9))
* **security:** refuse to start without the secrets that check requests, and drop the bootstrap password's default ([2cb875f](https://github.com/chrisihoby-dev/opira/commit/2cb875f4b39504b994861693d23e15d4ff400102))


### Documentation

* **env:** say the backends do not start without the signing and webhook secrets ([fd76bc6](https://github.com/chrisihoby-dev/opira/commit/fd76bc692f4440515ee9791956ac03e8d2fc5f14))
* **load-tests:** say how to start the book API and which token the admin simulations need ([ea98892](https://github.com/chrisihoby-dev/opira/commit/ea9889220395b42557ca59044f3a2fd0e5db2749))
* say Google sign-in is opt-in on Android and that sign-up follows the flag ([90db8bc](https://github.com/chrisihoby-dev/opira/commit/90db8bc13caafd1fd73827a7b3d860f212b6271f))
* **site:** list the real Google sign-in as checked ([f1d8a8f](https://github.com/chrisihoby-dev/opira/commit/f1d8a8f6d31845f3c20594a9ef6358720c86b94a))

## [2.1.3](https://github.com/chrisihoby-dev/opira/compare/v2.1.2...v2.1.3) (2026-12-21)


### Bug Fixes

* **book-api,user-core:** refuse a token when its revocation cannot be checked ([2467968](https://github.com/chrisihoby-dev/opira/commit/246796818d9248f6533fc54a3ac351557f8bd713))
* **book-api:** name the source in the failure upsert so MongoDB retries concurrent inserts ([ab21d86](https://github.com/chrisihoby-dev/opira/commit/ab21d860d69a4cc7ae8e70961332a9bf3bc23f99))
* **scraper:** keep a session's status when a harvest fails after another worker changed it ([9dca107](https://github.com/chrisihoby-dev/opira/commit/9dca107eaf756f05eeed8fdbeb68abc658c43a55))
* **scraper:** keep a session's status when recovery fails it after a worker started it ([d62d24b](https://github.com/chrisihoby-dev/opira/commit/d62d24bce014c3f0812e45099d0b60cdd8b3f602))
* **scraper:** mark a scraped book done only once it is stored, so a pause or a crash mid-batch no longer loses it ([dcb0ff4](https://github.com/chrisihoby-dev/opira/commit/dcb0ff481f56e3fb037e3dfc5b055fcbf8e478a3))
* **scraper:** name every source in a session's response, so a new source stops the compile there ([03b2ad3](https://github.com/chrisihoby-dev/opira/commit/03b2ad3fad52c945abc75ad2775a971d391496a1))
* **scraper:** refuse a token whose auth session has ended ([b98221b](https://github.com/chrisihoby-dev/opira/commit/b98221b91434197cc8be2c8027c60c4deb68e791))
* stop swallowing CancellationException in 25 runCatching blocks by using Arrow's catch ([599642e](https://github.com/chrisihoby-dev/opira/commit/599642e6975e6ea3abc4dacefa514893daf2c793))


### Refactoring

* **book-core,book-api:** checkCover raises its rejections instead of returning Either ([f49099f](https://github.com/chrisihoby-dev/opira/commit/f49099f318dd9f1898ed7ac56da3b679eb6c1f99))
* **book-core:** check each book into a named result and drop the Ior helper ([09c50b2](https://github.com/chrisihoby-dev/opira/commit/09c50b2b91ddd19fe9f8baf6366dd3dae2627ae5))
* catch failures with Arrow's catch and forbid runCatching ([713809e](https://github.com/chrisihoby-dev/opira/commit/713809eadcbbb1748fd2d0c9276c4559aa383f75))
* **user-core:** saga steps raise their errors instead of throwing ([dcadfa5](https://github.com/chrisihoby-dev/opira/commit/dcadfa5957cbebd570b51b73f15aa45cd73f67d1))
* **user:** give the auth push its own port type so it cannot be swapped with the store ([85838fc](https://github.com/chrisihoby-dev/opira/commit/85838fc7c95b279e7bf5b59b754e63b148d787c0))


### Build

* **book-core-domain:** drop two test libraries from the domain's main dependencies ([e7d90cf](https://github.com/chrisihoby-dev/opira/commit/e7d90cf44f33b75574a35905b166f5c5f3306b2f))
* **deps:** update Arrow to 2.4.0, which jitters every retry delay ([cd5c4bc](https://github.com/chrisihoby-dev/opira/commit/cd5c4bc69aa21ffbe6be38fb309c666ab2de59a0))
* **deps:** update Konsist to 1.0.0-beta.1 and put every production file in a checked layer ([b3fd474](https://github.com/chrisihoby-dev/opira/commit/b3fd4740b56e4143aba9a8be2d04a67cb1b1ce6e))
* **deps:** update Mongo driver, Coil, Firebase BoM, Liquibase, Kermit and Gradle ([4614c15](https://github.com/chrisihoby-dev/opira/commit/4614c15951f550d77c276c73287f65bcf007fe65))


### Documentation

* **architecture-check:** give today's reason for keeping the unused-import rule beside Detekt's ([cd23afd](https://github.com/chrisihoby-dev/opira/commit/cd23afd6682046d9f5432d189db9a4df30e17f9c))
* **site:** drop the Detekt gap that Detekt 2.0 closed ([7e8a17e](https://github.com/chrisihoby-dev/opira/commit/7e8a17eace56c05ebed3bbd2032b53dc1195a0a5))
* **site:** give each Concepts drawback its evidence, and drop one that was not a cost ([d4e4767](https://github.com/chrisihoby-dev/opira/commit/d4e47670472b4a918d54d18078ca1bfbda3c351c))
* **site:** list what the compiler stops at when a source is added, and what it does not ([a4c106f](https://github.com/chrisihoby-dev/opira/commit/a4c106f234d97a8f31f7098f9d8d9ad2f73dbc9b))
* **site:** make exercise 2 compile on today's code, and date the exercise times ([54ea6e1](https://github.com/chrisihoby-dev/opira/commit/54ea6e192fc5fa44792e476086a662c3c8472a93))
* **site:** make the Crossref demonstration and the triage example exact ([e878a43](https://github.com/chrisihoby-dev/opira/commit/e878a43ce1e7b8c8e05adb08567976be61956833))
* **site:** name all three principles' concepts in the Concepts link caption ([20999df](https://github.com/chrisihoby-dev/opira/commit/20999dfa8d5d52ffe654a57ecffb4d96eb19024a))
* **site:** open Home with what comes before the code: the business, its place and the build rules ([20a66f8](https://github.com/chrisihoby-dev/opira/commit/20a66f8f40500c9c81a6b9e5bcb3ea0829e2364f))
* **site:** say how long each experimental feature has been so and what its maintainers plan ([29c318d](https://github.com/chrisihoby-dev/opira/commit/29c318d9d7942849be2b0d6ea34b34d26e60f84e))
* **site:** say that a session's start is guarded by its lease, not by a conditional update ([38317ac](https://github.com/chrisihoby-dev/opira/commit/38317ac2fa85092783dc0aa7c1e17b25e8f6679a))
* **site:** say that Opira collects errors where a check can find several, not everywhere ([ed85750](https://github.com/chrisihoby-dev/opira/commit/ed85750818dc4ee28591790797f8a752d58c62c2))
* **site:** say which libraries the domain depends on, and why Arrow rather than Kotlin's Result ([3cb99d8](https://github.com/chrisihoby-dev/opira/commit/3cb99d81e8a7da4f69afdb57d553fef9f6f70663))
* **site:** show Arrow's sagas in Concepts 4 and make the context-parameter claims exact ([4fd9c5a](https://github.com/chrisihoby-dev/opira/commit/4fd9c5a5a00d9dd59ad265fe71d4bfc6fff1d930))
* **site:** show that two ports of one type could be swapped, and check it ([8501ae1](https://github.com/chrisihoby-dev/opira/commit/8501ae17adc23f968c43f1f9b2069879d4b15bac))
* **site:** show the layer rule that could not fail, and the Konsist beta it needs ([71d16fa](https://github.com/chrisihoby-dev/opira/commit/71d16fab9eb6aaef601c8b900edb00f73dc234d6))
* **site:** show two status changes that lacked their condition, and say which Evidence sections predate publication ([17524ee](https://github.com/chrisihoby-dev/opira/commit/17524eebb408fc8d6fe520597562596db65c4d1f))
* **site:** show what each part of the style buys, and claim only what the code shows ([727123d](https://github.com/chrisihoby-dev/opira/commit/727123d4f65736d89aadca3066b7eb88580c40a2))
* **site:** show what two scraper instances and a load run checked, and what stays unchecked ([abcf85e](https://github.com/chrisihoby-dev/opira/commit/abcf85e4739ca7933926d8b9c3b8d319e5365463))
* **site:** weigh the style's costs against its benefits, and why it fits LLM-assisted work ([135c02b](https://github.com/chrisihoby-dev/opira/commit/135c02bcd9c02c16365d82ecbbb0dc269556d6cc))

## [2.1.2](https://github.com/chrisihoby-dev/opira/compare/v2.1.1...v2.1.2) (2026-12-10)


### Bug Fixes

* the build prints no warning of ours; the routing test waits for a session by time ([67cd3a6](https://github.com/chrisihoby-dev/opira/commit/67cd3a686780a542bc199fd502fbeb2cefde31d4))

## [2.1.1](https://github.com/chrisihoby-dev/opira/compare/v2.1.0...v2.1.1) (2026-12-10)


### Documentation

* the site deploys from main only when site/ changes ([2f66e8e](https://github.com/chrisihoby-dev/opira/commit/2f66e8ec845cd171479587188f07cf42295c7d20))
* the site deploys from main only when site/ changes ([d8d1780](https://github.com/chrisihoby-dev/opira/commit/d8d1780ef3b70fd9161a3077217ed08bbe6df228))

## [2.1.0](https://github.com/chrisihoby-dev/opira/compare/v2.0.0...v2.1.0) (2026-12-10)


### Features

* **book-api,shared,composeApp,webApp:** a copied cover falls back to its source's link; admins see which sources are copied ([7110b0f](https://github.com/chrisihoby-dev/opira/commit/7110b0ff6f7705053d7b13a2b75f6b16f810b3d2))
* **book-api,webApp:** an admin uploads a cover to the stack's own storage ([c71de05](https://github.com/chrisihoby-dev/opira/commit/c71de053b8bc4c5da5f5082283df5e504c03208b))
* **book-api:** collected covers are copied from the sources the operator switches on ([52f1c9a](https://github.com/chrisihoby-dev/opira/commit/52f1c9a956892a931be95fdfec7a3bd68f412812))
* **book-core,book-api:** a book can be saved with a cover from the stack's storage ([4d417f8](https://github.com/chrisihoby-dev/opira/commit/4d417f8a71abbc97810dcf9b3ff7c2e4018b39d3))
* **book-core,book-api:** a copied cover keeps its original link and is not downloaded again ([f15be15](https://github.com/chrisihoby-dev/opira/commit/f15be15138786cb099194741141d7ec970f7b31e))
* **book-core,book-api:** an uploaded cover is checked and stored in Supabase Storage ([e693751](https://github.com/chrisihoby-dev/opira/commit/e693751a04a10cfb932746e68bfb0e5f66be4da5))
* **book-core,book-api:** collected covers can be copied, per source, into the stack's storage ([27d6f5e](https://github.com/chrisihoby-dev/opira/commit/27d6f5e99599c51d28dbe67db44c226de1a1ddb4))
* **book-core,book-api:** covers of books already in the catalogue can be copied, one source at a time ([05546bb](https://github.com/chrisihoby-dev/opira/commit/05546bb7110f65bcaea5c01b936a109c333aa875))
* **book-core,scraper,webApp:** collect books from Crossref, the open metadata of DOIs ([6e40c2d](https://github.com/chrisihoby-dev/opira/commit/6e40c2d7620179cb7a558cbebc5375834e2880c7))
* **composeApp,webApp:** a cover stored on the stack's storage shows on the web and mobile ([8a1a8d2](https://github.com/chrisihoby-dev/opira/commit/8a1a8d211347353d95162daec38afcf19569e531))


### Bug Fixes

* **book-api,common-jvm:** the book API calls itself Opira, not Asphalte ([a6add88](https://github.com/chrisihoby-dev/opira/commit/a6add88162054930d90fa02af34440fd681e3790))
* **book-api:** the cover backfill's undo says it is an undo; .env.example explains .env.docker ([3474304](https://github.com/chrisihoby-dev/opira/commit/3474304111a8404019c0f164b0d1b55fe7bf2017))
* **book-core,scraper,webApp:** an admin's pause never overwrites a finished session ([14a2d5a](https://github.com/chrisihoby-dev/opira/commit/14a2d5a7415622be414dac9227cac0c3d5d91898))
* **book-core,scraper:** every automatic pause is one atomic step with its reason ([85ac248](https://github.com/chrisihoby-dev/opira/commit/85ac24855eef1bf3622864257715d49273516efd))
* **book-core:** the collection engines never lose or revive a session status ([0adf0cb](https://github.com/chrisihoby-dev/opira/commit/0adf0cb35eaec329aba6b514992c19f033566d6c))
* **scraper,book-api:** Google Books covers are stored as https links ([ce0ffce](https://github.com/chrisihoby-dev/opira/commit/ce0ffce180d5e5abe33a78276ce3e0ca00adab1f))
* **scraper,webApp:** keep every collection source within pace limits ([8043566](https://github.com/chrisihoby-dev/opira/commit/8043566ac494e90ec04e11213172073d1d3bf64d))
* **shared,webApp:** a failed mobile login logs its cause; the bundled API description is current ([70c0608](https://github.com/chrisihoby-dev/opira/commit/70c0608e9d6b72eb673b9a0c67841c88e5721cc4))


### Build

* **book-api:** Koog 1.4.0 on stable artifacts; model call failures keep their real status ([68ada71](https://github.com/chrisihoby-dev/opira/commit/68ada7165f6f8eae6009ea62c96a701c48120d01))
* Detekt 2.0.0-alpha.7, with its type-resolved tasks in ./gradlew detekt ([3d69dec](https://github.com/chrisihoby-dev/opira/commit/3d69decee9fe839ed03f7f61941ac1b02a1bedfa))
* Detekt runs the 41 type-resolved rules that phase 1 kept off ([ec1354d](https://github.com/chrisihoby-dev/opira/commit/ec1354d36f446228e74770f5eb3f1e25240e4ad1))
* move to Kotlin 2.5.0, Compose Multiplatform 1.13.0 and current libraries ([5b968d6](https://github.com/chrisihoby-dev/opira/commit/5b968d62fe9b83b3bff068818e03fde72cfada35))
* the Gradle daemon runs on the JetBrains Runtime 21 ([663c095](https://github.com/chrisihoby-dev/opira/commit/663c0955d873f0e09cbd97cbc4b2d72006e8802a))
* the Gradle daemon runs on the JetBrains Runtime 25 ([6abf869](https://github.com/chrisihoby-dev/opira/commit/6abf869f431bd40a621516931a0c905f5ea82157))
* the JVM code targets and runs on Java 25; Android code stays on 21 ([b50ce2c](https://github.com/chrisihoby-dev/opira/commit/b50ce2c2de2dc58a45f3bc2d41dbe1317b23fb98))


### Continuous Integration

* current GitHub Actions, the web build on Node.js 26 and Gradle 9.9.3 ([13bcdb6](https://github.com/chrisihoby-dev/opira/commit/13bcdb6b79c2635d8a827956a5dda901ef0ecbbb))
* run CI on develop; release-please keeps a Release PR, tags releases and writes CHANGELOG.md ([281c129](https://github.com/chrisihoby-dev/opira/commit/281c129da5f4efabc7f58c7ea6df146880e8c3d4))


### Documentation

* **site:** link the demonstration commit, Crossref, from the evidence and the exercises ([25db28a](https://github.com/chrisihoby-dev/opira/commit/25db28aac4c65e5a77e81a2027e2ed7268b38970))

## 2.0.0 (2026-12-02)

First public version: the export of the private 1.x line into this repository. Its history stays private; this entry
says what changed from the last private version.

### ⚠ BREAKING CHANGES

* The Bookshop scraper, its anti-bot code and its domain rules are removed: only open sources remain.
* Project Gutenberg is collected through the Gutendex API, which replaces the Gutenberg HTML scraper and Open Library.

### Features

* books.toscrape.com, a site made for scraping practice, is the scrape source.
* One command runs everything: `docker compose up` builds the backend images inside Docker, starts a self-hosted
  Supabase subset (auth and storage) and seeds a catalogue of public-domain books.
* The web app reads its configuration at run time; Google sign-in and Google Books show only when configured.
* The public showcase site (`site/`).

### Versions

* Before this version, each module had its own version (the last private ones were 1.1.1 to 1.29.0). From now on
  Opira has one version, for every module, the Android app and the web app.
