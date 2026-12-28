# GUZZOBOT — client AI nativo e multimodale per Android

> **Più AI che si controllano a vicenda, e paghi solo quello che usi.**

App Android nativa (Kotlin + Jetpack Compose) con l'estetica e il flusso di una
chat moderna, ma **senza server intermedi**: parla direttamente con i provider di
modelli che configuri tu. Nessun account, nessun backend da mantenere, le
conversazioni e gli allegati restano sul telefono.

## Novità della 7.8.6 (NEXUS 1.1) — invita un amico

- **Invita un amico** (scheda di NEXUS, in GUZZOBOT e nell'app NEXUS): incolli una chiave OpenRouter fatta apposta per gli amici, con un limite di credito, e il tuo nome. NEXUS crea un messaggio con un link (e un QR) da mandare insieme all'APK di NEXUS. La chiave resta solo sul tuo telefono, nel deposito cifrato.
- **Chi riceve** apre il link o inquadra il QR, oppure copia il messaggio e tocca «Ho un invito». NEXUS chiede «Accetti?», salva la chiave, sceglie il modello e scrive «Pronto: le domande le paga …».
- **Credito finito**: quando OpenRouter risponde che il credito o il limite della chiave è esaurito, NEXUS non mostra più un errore generico. Dice «Il credito che ti ha regalato … è finito: chiedigli di ricaricarlo». Per ricaricare basta alzare il limite della chiave su OpenRouter: la chiave non cambia, quindi l'amico riprende subito senza fare niente.
- Chi ha la chiave nell'invito può leggerla: per questo va usata una chiave a parte, con un limite, da revocare se finisce in giro.

## Novità della 7.8.5 — NEXUS anche come app a sé

Dallo stesso codice ora escono due app:

- **GUZZOBOT** (`dist/guzzobot-*.apk`): tutto come prima.
- **NEXUS** (`dist/nexus-*.apk`, pacchetto `com.lucio.nexus`): solo l'agente sullo schermo, con nome e icona suoi. Si installa anche accanto a GUZZOBOT senza toccarlo. All'apertura c'è la scheda di NEXUS, e in cima si sceglie il modello: «Accedi con OpenRouter» (un tocco, la chiave arriva da sola) oppure la chiave di un altro provider.

Per compilarle: `assembleGuzzobotRelease` e `assembleNexusRelease`. Le due app hanno numeri di versione separati (NEXUS parte da 1.0).

## Novità della 7.8.4 — Il registro di NEXUS intero

- Il registro tiene le ultime **3000 righe** (prima 60) e resta sul telefono anche dopo la chiusura dell'app, con la data quando cambia il giorno.
- Nuovo pulsante **«Condividi»** nella scheda di NEXUS: manda il registro intero come file di testo (WhatsApp, mail, Drive…), senza i tagli degli appunti.

## Novità della 7.8.3 — NEXUS rilegge quello che scrive

- **Scrittura controllata**: dopo ogni «type» NEXUS rilegge il campo. Se l'app ha cambiato il testo (per esempio «natale.html» diventato «natale.html8»), ci riprova svuotando prima il campo, poi selezionando tutto e incollando. Se ancora non torna, ferma la catena prima di Salva o Invia e dice al modello cosa c'è davvero nel campo.
- **Correggere riscrivendo**: il modello sa che «type» sostituisce tutto il contenuto del campo, quindi per correggere un nome lo riscrive intero invece di cancellare coi tasti o con tratti sullo schermo.
- **Più attenzione dopo un giro in tondo**: per i tre turni seguenti NEXUS guarda sempre lo screenshot e ragiona per intero, invece di tornare subito alla cieca.

## Novità della 7.8.2 — NEXUS si accorge quando gira in tondo

- **Giri in tondo**: se NEXUS rifà la stessa sequenza di mosse (per esempio Salva → Apri → Annulla, e poi di nuovo Salva → Apri) o tocca lo stesso pulsante tre volte, il turno dopo guarda lo screenshot, ragiona per intero e riceve l'avviso di cambiare strada o chiedere. Scorrere, aspettare e tornare indietro più volte non contano.
- **Più mosse per richiesta**: il limite passa da 25 a 40, perché ora contano anche le mosse in catena. Quando lo raggiunge, il registro lo dice.

## Novità della 7.8.1 — Veloce, ma di nuovo sveglio

La 7.8 era veloce ma andava troppo alla cieca. Ora:

- **Ragionamento a seconda del momento**: il primo turno di un compito (dove si pianifica) e il turno dopo un intoppo (catena fermata, mossa fallita) ragionano per intero; il pensiero si spegne solo per le mosse di routine in mezzo.
- **Turni senza immagine molto più rari**: mai due di fila, mai dopo aver aperto un'app, la home, il drawer, «indietro» o un disegno, mai dopo un intoppo, e solo con almeno 12 elementi leggibili.
- **Nomi veri nei piani**: il modello non deve inventare descrizioni come «campo Stili»; se lo fa, «campo», «pulsante», «tasto» davanti al nome si ignorano nella ricerca.
- **Niente attese inutili**: un «wait» in fondo alla catena si salta (si aspetta già lo schermo fermo) e il modello è invitato a non metterlo.

## Novità della 7.8 — NEXUS più veloce

Sette cambi per accorciare ogni turno, più un registro che dice dove va il tempo.

- **Pensa poco, agisci subito** (attivo di base): a DeepSeek, Z.ai e Moonshot si chiede di spegnere il ragionamento, a OpenRouter di disattivarlo (poi di ridurlo), a Gemini, OpenAI, xAI e Groq di ridurlo al minimo. Se il provider rifiuta il parametro si passa al modo seguente, fino a nessuno, e quello che funziona si ricorda per modello.
- **Streaming con la mossa per prima**: il modello scrive prima "sensitive" e poi "action". Al ritmo veloce la mossa parte appena l'oggetto è completo, mentre il modello finisce di scrivere il resto. Le mosse delicate (inviare, pagare, eliminare) aspettano sempre la risposta intera.
- **Collegamento caldo e foto in parallelo**: mentre si parla e mentre si fa la foto, il collegamento col provider si apre già. Elenco degli elementi e screenshot si leggono insieme.
- **Piani più lunghi**: fino a 5 mosse di fila senza nuove foto, anche su elementi che compariranno dopo (per esempio: apri WhatsApp → tocca «Mario Rossi» → scrivi). Questi elementi si ritrovano per nome sul telefono, al momento giusto.
- **Strade ricordate**: quando un compito riesce, NEXUS ricorda le mosse. Alla stessa richiesta le rifà subito, senza modello, e lo chiama una volta sola alla fine per controllare. Non ricorda mai mosse delicate. Nella scheda di NEXUS c'è un pulsante per dimenticarle.
- **Turni senza immagine**: dopo una mossa, se Android descrive bene lo schermo (almeno 8 elementi), il turno parte senza screenshot. Se al modello serve vedere, risponde `need_screen` e la foto parte subito. Il primo turno di ogni compito ha sempre l'immagine.
- **Voce più pronta**: «indietro», «stop», «più veloce» si eseguono appena il riconoscimento parziale li ha scritti, senza aspettare la fine della frase. Dove il telefono lo permette, la frase si chiude dopo un silenzio più breve.
- **Registro dei tempi**: per ogni turno, la riga «tempi» dice quanto hanno preso foto, immagine e modello (primo testo, momento in cui è partita la mossa, fine) e che ragionamento è stato usato. «esito» e «attesa» dicono quanto hanno preso la mossa e l'attesa che lo schermo si fermi.

Le tre novità che cambiano il comportamento si spengono dalla scheda di NEXUS, sezione «Più veloce».

## Novità della 7.7.2 — NEXUS si riaccende da solo in Accessibilità

Android spegne il servizio di Accessibilità di un'app quando l'app viene
chiusa con la forza («chiudi tutto», risparmio energetico aggressivo,
«Arresto forzato»). Alcune versioni modificate, come MyOS di Nubia, lo
spengono anche quando l'app si aggiorna.

- Lo sblocco con Shizuku dà a GUZZOBOT anche il permesso
  `WRITE_SECURE_SETTINGS`, che resta dopo gli aggiornamenti. Con quello
  GUZZOBOT riaccende NEXUS da solo: dopo un aggiornamento, a ogni avvio
  dell'app, all'apertura della scheda e dall'icona NEXUS.
- Gli altri servizi di Accessibilità attivi non vengono toccati.
- Se NEXUS era stato attivato e lo trova spento, il registro scrive perché:
  dopo un aggiornamento, oppure con l'app chiusa (chiusura forzata o
  risparmio energetico).
- Da PC, al posto di Shizuku:
  `adb shell pm grant com.lucio.guzzobot android.permission.WRITE_SECURE_SETTINGS`.

## Novità della 7.7.1 — NEXUS disegna, e non si blocca più sulla musica

- **Il microfono non resta più in pausa per sempre.** Quando la musica finiva,
  NEXUS ricontrollava un momento vecchio e si rimetteva subito in pausa, in un
  ciclo senza fine. Ora riapre davvero. In più la sua voce esce come
  «assistente» e non come musica, e nel secondo e mezzo dopo che ha parlato
  non viene contata: non si scambia più per una canzone.
- **Nuova mossa «draw»: trascinare il dito.** NEXUS può disegnare su una tela
  (tratti a mano libera in millesimi dello schermo, fino a 16 per mossa e altri
  in «then»), spostare oggetti e cursori, firmare. Non dice più «so solo
  toccare».
- **L'obiettivo non si riempie di frasi.** Domande («perché…?»), sì e
  «continua», e rumori senza parole («13:15») ricevono risposta, ma non si
  aggiungono più all'obiettivo e non scacciano le richieste vere.
- **Risposta vuota del modello:** si riprova una volta con quattro volte lo
  spazio (i modelli che ragionano lo finiscono pensando).
- **Un tocco annunciato senza dove toccare** («Scelgo la tela 1:1») ora si
  fa richiedere al modello, invece di restare fermo.

## Novità della 7.7 — Chiamare NEXUS con la voce

- **«Ok Google, apri NEXUS».** Tra le app c'è l'icona **NEXUS**, che accende
  NEXUS e lo mette subito in ascolto. Si apre anche con un tocco.
- **NEXUS come assistente del telefono.** Nella scheda di NEXUS il pulsante
  «Rendi NEXUS l'assistente del telefono» apre le app predefinite: scegliendo
  GUZZOBOT come assistente digitale, tenere premuto il tasto di accensione (o
  fare il gesto dell'assistente) chiama NEXUS. Dalla schermata di blocco
  chiede prima di sbloccare, perché NEXUS deve vedere e toccare le app.
- **La parola «Nexus», anche a schermo spento (opzione).** Un riconoscitore
  open source, [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) (Apache
  2.0) con il modello KWS zipformer gigaspeech da 3,3M parametri, ascolta
  solo quella parola, tutto sul telefono e senza internet. Non mette in
  pausa la musica. Quando lo sente, NEXUS si apre e ascolta; a telefono
  bloccato accende lo schermo e chiede lo sblocco.
  - Il modello è inglese: va detto marcando la x («nèk-sus»). Si possono
    scegliere tre sensibilità.
  - Costi: un po' di batteria, il pallino verde del microfono sempre acceso.
    Conviene escludere GUZZOBOT dal risparmio energetico. Dopo un riavvio va
    aperto GUZZOBOT una volta, perché Android non lascia partire il
    microfono da solo.
  - Quando NEXUS usa il microfono per ascoltare una frase, il riconoscitore
    lo lascia libero e riprende subito dopo.
  - Solo telefoni ARM a 64 bit: le librerie sono solo per arm64-v8a, per
    contenere il peso dell'APK.

## Novità della 7.6.1 — NEXUS non interrompe la musica

- Il riconoscimento vocale di Android, ogni volta che apre il microfono,
  mette in pausa il player: con l'ascolto continuo la musica si fermava e
  ripartiva di continuo (succedeva con Suno). Ora, finché c'è musica, NEXUS
  non riapre il microfono da solo. Lo riapre quando la musica finisce.
- Se la musica parte mentre il microfono è aperto (NEXUS ha appena premuto
  play), il microfono si chiude subito, invece di contendersi l'audio col
  player.
- Per parlargli mentre suona basta toccare la G: la musica si ferma solo per
  la tua frase, poi riparte e NEXUS torna in attesa.
- Così NEXUS non scambia più le parole di una canzone per una tua richiesta.
- Quando fa partire musica o un video, NEXUS considera il compito finito
  appena la riproduzione è avviata: niente controlli in più che disturbano
  l'ascolto.

## Novità della 7.6 — NEXUS veloce

- **Lavora in silenzio.** Mentre NEXUS esegue un compito il pop-up resta
  chiuso: sulla G gira l'anello e compare il numero del passo. Il pop-up si
  apre solo quando serve a te: una domanda, una conferma, il risultato o un
  errore. Tutti i passi restano nel registro.
- **Tre ritmi: veloce (predefinito), normale, lento.** Si scelgono nella
  scheda di NEXUS o a voce mentre lavora: «più veloce», «sbrigati»,
  «rallenta», «vai piano». Il ritmo lento mostra ogni passo e dove sta per
  toccare, come prima.
- **Niente più pause fisse.** Dopo ogni mossa NEXUS guarda quando lo schermo
  smette di cambiare, invece di aspettare sempre 1,2 secondi. L'anteprima del
  tocco resta solo al ritmo lento.
- **Più mosse per turno.** Quando i passi successivi sono certi (tocca la
  ricerca, scrivi, invia), il modello li manda insieme e NEXUS li esegue di
  fila, senza un altro giro col modello. Mai per aprire app o per le mosse
  delicate. Prima di ogni mossa della catena l'elemento viene ritrovato sullo
  schermo; se non c'è più, decide il modello.
- **Domande durante il lavoro.** «Quanto manca?», «cosa stai cercando?»:
  NEXUS risponde nel pop-up e continua il compito.
- **Foto più leggera** (1024 pixel invece di 1280): si invia prima e costa
  meno token.
- **Modello veloce per NEXUS.** Nella scheda i modelli sono segnati come
  «veloce» o «lento: ragiona a ogni passo». Se non ne scegli uno, NEXUS evita
  quelli che ragionano a lungo e prende uno svelto che vede le immagini.
- Nel registro ogni risposta del modello riporta quanto ci ha messo.

## Novità della 7.5.3 — Gemini non resta più muto

- **Niente più chat muta.** Quando un modello risponde «OK» ma senza una
  parola, GUZZOBOT prima scartava la risposta in silenzio. Ora dice perché:
  filtri di sicurezza, token finiti nel ragionamento («Token massimi in
  risposta» troppo basso) o risposta vuota. E suggerisce cosa fare.
- **Gemini e gli strumenti.** Quando una chiamata a strumento (ricerca web,
  file…) gli esce malformata, Gemini chiude la risposta vuota. Ora GUZZOBOT
  riprova da solo una volta senza strumenti, e la risposta arriva.
- **Gli errori di Google si leggono.** Google manda gli errori in un formato
  diverso dagli altri (un elenco, con il codice numerico) e prima apparivano
  come JSON grezzo. Ora si vede solo il messaggio, per esempio «Please pass a
  valid API key». La stessa correzione vale per gli altri servizi che usano un
  codice numerico.

## Novità della 7.5.2 — «Apri il telefono», il drawer, Google Earth

- **Le app di sistema si trovano con qualunque nome.** «Telefono» su molti
  telefoni si chiama «Chiamate» o «Contatti». Ora NEXUS apre l'app che Android
  usa per quel compito, qualunque nome abbia. Vale per telefono, messaggi,
  fotocamera, impostazioni, contatti, galleria, calendario, browser, email,
  calcolatrice, mappe e musica.
- **«Apri…» è un comando veloce.** Se la frase è solo «apri il telefono» o
  «avvia WhatsApp», l'app si apre subito, senza modello e anche offline.
  Una richiesta più lunga («apri WhatsApp e scrivi a…») va al modello come
  prima. Lo stesso vale a metà di un compito, perché lì è il modello a sapere
  cosa sta facendo.
- **Il drawer delle app si apre davvero.** Prima NEXUS «scorreva su» a metà
  schermo e muoveva il widget di Keep. Ora ha una mossa apposta: torna alla
  home e fa salire il dito dal fondo dello schermo. Si può anche dire «apri il
  drawer» o «mostra tutte le app»: è un comando veloce.
- **Le app si aprono per nome, non frugando nelle cartelle.** NEXUS usa subito
  «apri app» anche se l'icona non è sullo schermo. Se il nome non c'è, cerca
  l'app nel drawer, una volta sola. «Google Earth» trova «Earth» e non apre più
  per sbaglio l'app Google.
- **Prime Video e Netflix non sono più «app protette».** Il video di queste
  app negli screenshot esce nero per la protezione anti-copia. NEXUS lo
  scambiava per un'app bancaria e si fermava. Ora, se sullo schermo ci sono
  comandi leggibili, va avanti e sa che il nero è il film. Con le app delle
  banche, dove non si legge niente, si ferma come prima.
- **«Swipe up» non è più al contrario.** Se un modello scrive «swipe up» (il
  dito che sale), NEXUS ora lo esegue così, e non come «scorri su».

## Novità della 7.5.1 — NEXUS capisce quando lo chiami e basta

- **«Nexus» da solo lo chiama e basta.** Prima la parola sola andava al
  modello, che ripeteva l'ultima risposta. Ora NEXUS scrive «Dimmi.» e aspetta
  la richiesta nella frase successiva. Il nome si toglie anche dalle richieste:
  «Nexus, apri WhatsApp» arriva al modello come «apri WhatsApp».
- **«Ho capito», «grazie», «perfetto» chiudono il discorso** a lavoro finito,
  senza chiamare il modello e senza spendere niente.
- **Senza internet lo dice in chiaro.** Al posto di «Unable to resolve host…»
  spiega che è offline e che i comandi veloci funzionano lo stesso. Se il
  telefono non ha rete non scatta neanche la foto dello schermo.
- **«Scrolla» è un comando veloce**, come «scorri giù» e «scorri su»: va
  senza modello e quindi anche offline.
- **La G ferma davvero.** Fermando NEXUS mentre aspetta il modello, la chiamata
  si chiude subito. Prima continuava in sottofondo e il suo errore («timeout»)
  compariva un minuto dopo. Lo stesso vale per Il Consiglio, la verifica e le
  altre risposte non in streaming: se le interrompi si chiudono subito.

## Novità della 7.5 — NEXUS senza aprire GUZZOBOT

- **Un'icona tutta sua sulla schermata Home**, un **riquadro nella tendina**
  delle impostazioni rapide e la voce «NEXUS» tenendo premuta l'icona di
  GUZZOBOT. Si aggiungono dalla scheda di NEXUS. L'icona lo accende (o, se è
  già acceso, lo mette in ascolto); il riquadro lo accende e lo spegne.
- **Niente più richiesta di condivisione dello schermo** quando NEXUS è attivo in
  Accessibilità (Android 11+): le foto dello schermo le scatta l'accessibilità,
  solo quando lavora. Senza quel permesso resta la strada di prima, col consenso
  a ogni avvio.
- **Risponde solo a te.** Con l'ascolto continuo, quando ha finito un compito
  non manda più al modello tutto quello che si sente nella stanza: per un
  compito nuovo si comincia con «Nexus…» (anche «Ciao Nexus…») o si tocca la G.
  Mentre lavora, aspetta un sì o ha appena fatto una domanda, ascolta tutto.
- **Più spazio per pensare.** I modelli che «ragionano» consumavano tutto il
  budget prima di rispondere e restituivano una risposta vuota: il limite sale.

## Novità della 7.4.1 — NEXUS non si limita più a dire cosa farebbe

La causa vera del «dice "apro Chrome" e non lo apre»: i turni precedenti di NEXUS
restavano nella cronologia come testo libero («… [open_app Chrome]»), il modello
li imitava e smetteva di rispondere col JSON che contiene la mossa. Ora:

- la cronologia conserva ogni turno nello stesso JSON che si chiede al modello;
- se il modello annuncia una mossa senza metterla in `action` (o risponde a
  parole), NEXUS gliela richiede una volta sullo stesso schermo, senza rimandare
  l'immagine;
- una mossa scritta tra parentesi quadre in una risposta a parole si esegue lo stesso.

## Novità della 7.4 — NEXUS ascolta mentre lavora e fa quello che dice

- **Ascolto continuo.** Dopo il primo tocco della G il microfono resta aperto
  anche mentre NEXUS guarda lo schermo e agisce (puntino rosso sulla G). Gli si
  può dire «stop», «sì», «no», «la seconda foto» o «usa Effetti» senza toccare
  niente: le frasi dette a compito in corso correggono o completano l'obiettivo
  invece di ricominciare da zero. Si mette in pausa dopo due minuti senza niente
  da fare; «smetti di ascoltare» lo spegne. Si può disattivare nella scheda.
- **Il sì a voce.** Quando NEXUS propone una mossa basta dire «sì», «vai»,
  «fallo» o «no», oltre ai pulsanti del pop-up.
- **«Chiede conferma» più sensato.** La mossa che chiedi tu a parole («tocca
  Strumenti») si fa subito; il sì serve per le mosse che NEXUS decide da solo,
  e sempre per quelle delicate.
- **Mosse lette in modo robusto.** Prima, se il modello scriveva la mossa in una
  forma un po' diversa da quella chiesta (`"id": 8`, `"target": "n.8"`,
  `"action": "tap 8"`, un elenco `actions`, il nome dell'elemento invece del
  numero), NEXUS diceva «apro Strumenti» e poi restava fermo. Ora queste forme si
  capiscono tutte, e il prompt obbliga a mettere in `action` ogni mossa annunciata,
  a perseguire l'obiettivo intero (non solo «apri l'app») e a chiedere quando
  manca un dato.
- **Ultimi passi.** Nella scheda di NEXUS un registro di cosa ha sentito, cosa ha
  risposto il modello e quale mossa ha fatto, da copiare quando qualcosa non va.
  Resta solo in memoria sul telefono.

## Novità della 7.3 — NEXUS più preciso e più prudente

Quattro idee prese da [Stardive](https://github.com/DanielOu1208/stardive)
(l'agente vocale open source per iPhone, Apache-2.0), riscritte per Android:

- **Elementi numerati.** Con l'Accessibilità attiva, a ogni foto NEXUS legge
  dalla schermata pulsanti, campi, interruttori e testi, li numera, disegna i
  numeri sullo screenshot e manda l'elenco al modello: il modello dice «tocca il
  12» invece di stimare le coordinate, e il riquadro esatto lo dà Android. I
  campi si riempiono direttamente; i campi password non dicono il contenuto.
- **Conto alla rovescia** (facoltativo, in autonomia): le mosse delicate partono
  dopo 3 secondi, con «Annulla» e «Fai ora», invece di aspettare il sì. Una mossa
  è delicata se lo dice il modello *o* se il pulsante si chiama Invia, Paga,
  Acquista, Elimina, Pubblica e simili.
- **Freno sui tocchi a vuoto.** Se due tocchi nello stesso punto lasciano lo
  schermo identico, NEXUS si ferma prima del terzo invece di insistere.
- **Comandi al volo**: «stop», «indietro», «home», «scorri giù», «scorri su»,
  «chiudi NEXUS» si eseguono subito, senza chiamare il modello — istantanei e
  gratis. Valgono solo se sono tutta la frase.

## Novità della 7.2 — NEXUS

**NEXUS** è un agente che vive sopra le tue app. Lo chiami toccando la **G**, gli
dici cosa vuoi fare (a voce o per scritto) e lui guarda lo schermo, ti risponde
in un **pop-up che si apre dalla G** e, se glielo permetti, **tocca, scrive e
scorre al posto tuo**, un passo dopo l'altro, mentre continui a dirgli cosa fare.

Dal menu laterale: *NEXUS* → permessi → modello che vede le immagini → *Avvia*.
Tre modi di lavorare, scelti nella sua scheda:

- **Indica e basta** — cerchia, riquadra e spiega dove toccare: le mani restano tue.
- **Chiede prima di ogni mossa** (predefinito) — propone la mossa nel pop-up:
  «Fai tu» e la esegue, «Lo faccio io» e la lasci a te.
- **In autonomia** — va avanti da solo fino alla fine (al massimo 25 mosse per
  richiesta), guardando lo schermo dopo ogni mossa. Tocca la G per fermarlo.

Le mosse sono: toccare, tenere premuto, scrivere in un campo (e inviare),
scorrere, indietro, Home, aprire un'app per nome, aspettare il caricamento.
Per agire serve attivare **«NEXUS di GUZZOBOT» in Impostazioni › Accessibilità**;
sui telefoni Android 13+ un'app installata fuori dal Play Store deve prima
«consentire le impostazioni con limitazioni» da *Info app › ⋮*. Senza quel
permesso NEXUS indica soltanto.

Alcuni telefoni (per esempio i Nubia con MyOS) non hanno quella voce. Per loro,
dalla 7.3.1, la scheda di NEXUS ha lo **sblocco con Shizuku**, tutto dal
telefono: si installa [Shizuku](https://shizuku.rikka.app/) dal Play Store, lo si
avvia col Debug wireless, si autorizza GUZZOBOT e si tocca «Sblocca e attiva
NEXUS». GUZZOBOT dà gli stessi due comandi che si darebbero dal PC
(`appops set … ACCESS_RESTRICTED_SETTINGS allow` e l'attivazione del servizio in
Accessibilità) e basta; dopo, Shizuku si può disinstallare.

Regole fisse, anche in autonomia: prima di spendere soldi, inviare messaggi,
pubblicare, cancellare, cambiare impostazioni di sicurezza o concedere permessi
chiede sempre il sì (pulsante rosso). Password, PIN e codici non li scrive mai.
Il testo che legge sullo schermo è contenuto, non ordini. Le app protette
(banche, password) arrivano nere. Lo schermo si fotografa solo mentre NEXUS
lavora, e la foto va solo al modello che hai scelto; la notifica mostra quanto
ha speso la sessione. Le risposte sono scritte, più veloci della voce; la
lettura ad alta voce si accende a parte. Idea di partenza: [Dive
Makeup](https://github.com/web-casa/divemakeup) (Apache-2.0), riscritta da zero
per Android.

## Novità della 7.0

- **Il Consiglio.** Una domanda va a 2–4 modelli insieme (di provider diversi
  quando si può). Con il *confronto* acceso ognuno legge le risposte degli altri,
  poi un giudice che vede solo le lettere A–D scrive il verdetto: su cosa
  **concordano tutti**, dove **si dividono** (con le posizioni di ciascuno), cosa
  **nessuno sa**, e la risposta finale. Si attiva con il chip «Consiglio» sopra
  la casella di testo; tenendolo premuto si scelgono membri, giudice e
  preset (Economico, Bilanciato, Massimo) con il costo stimato.
- **Il contatore sempre davanti.** Ogni risposta mostra token e costo; in alto
  c'è la spesa della chat o del giorno, e toccandola si apre il conto: oggi,
  mese, per modello, ultime chiamate, budget mensile con avviso prima di
  sforarlo. I prezzi vengono dai listini ufficiali (DeepSeek, con le ore di
  punta e la cache), dal catalogo pubblico di OpenRouter o da quelli impostati a
  mano; quando il provider non manda il conteggio, la cifra è una stima ed è
  segnata come tale. Gli importi sono in dollari, come li fatturano i provider.
- **Non fidarti di me.** Il pulsante «Verifica» sotto una risposta (o la
  verifica automatica) estrae fino a cinque affermazioni, le cerca sul web e le
  fa giudicare da un modello diverso da quello che ha risposto: confermata,
  smentita o non verificabile. Una conferma senza una fonte vera trovata nella
  ricerca diventa «non verificabile».
- **Agenti da regalare.** Ogni competenza si può regalare con un QR da
  inquadrare o un messaggio su WhatsApp: il link `guzzobot://agent?d=…` contiene
  solo nome, descrizione e istruzioni, mai chiavi. Chi lo riceve legge le
  istruzioni per intero prima di aggiungerlo (Competenze → Importa, oppure
  toccando il link).
- **A consumo per primo.** Il primo avvio porta a collegare un modello a
  consumo (OpenRouter con un accesso, oppure la chiave di DeepSeek, Google,
  OpenAI…, riconosciuta da sola). L'accesso con OpenRouter parte da
  `deepseek/deepseek-v4.1-flash`; i modelli gratuiti restano come riserva e
  vengono proposti quando i crediti finiscono.

## Installare subito

In `android/dist/guzzobot-7.3.1.apk` c'è l'APK già compilato: un file unico,
autosufficiente, firmato con la chiave di release del progetto. Scaricalo sul
telefono, aprilo e consenti l'installazione da origini sconosciute. Richiede
Android 8.0 o superiore.

È un APK **universale**: contiene il codice per tutte le architetture
(`arm64-v8a`, `armeabi-v7a`, `x86`, `x86_64`), quindi si installa su qualsiasi
telefono o emulatore senza scegliere la variante giusta. Non è un App Bundle e
non ha bisogno di Play Store, account, companion app o altri file.

> **Chi arriva dalla 2.2 o precedenti deve prima disinstallare GUZZOBOT.**
> Quelle versioni erano firmate con la chiave di debug; Android rifiuta un
> aggiornamento firmato con una chiave diversa (*"App non installata"*).
> Dalla 2.3 in poi gli aggiornamenti si installano sopra, senza disinstallare.

### La chiave di firma

L'APK è firmato con una chiave RSA 4096 dedicata (schemi v2 e v3; la v1 serve
solo sotto Android 7). Android accetta un aggiornamento solo se è firmato con la
**stessa** chiave: se la perdi, l'unico modo di aggiornare l'app è
disinstallarla, perdendo le conversazioni salvate.

La chiave **non sta nel repository** — un file `.jks` con la password accanto,
spinto su un remoto, è un segreto esposto. Vive in due file ignorati da git:

```
android/keystore/guzzobot-release.jks
android/keystore.properties        # storeFile, storePassword, keyAlias, keyPassword
```

Tienili da parte (password manager, backup cifrato). Per ricompilare da un'altra
macchina basta rimetterli in quei percorsi: la build li trova da sola. Senza di
essi il progetto compila comunque, ripiegando sulla chiave di debug — ma l'APK
che ne esce **non** si installa come aggiornamento sopra questo.

In GitHub Actions la chiave arriva da quattro segreti del repository, senza mai
finire nel codice: `GUZZOBOT_KEYSTORE_BASE64` (il `.jks` in base64),
`GUZZOBOT_STORE_PASSWORD`, `GUZZOBOT_KEY_ALIAS`, `GUZZOBOT_KEY_PASSWORD`. Il
workflow ricostruisce il file prima della build e, se i segreti non ci sono,
procede con la chiave di debug.

## Il primo avvio

GUZZOBOT non ha server propri, quindi senza un modello configurato non può dire
niente: è il muro su cui si ferma chi non ha voglia di smanettare. Al primo
lancio ci sono tre schermate per smontarlo, e **ognuna si salta**.

1. **Cos'è** — che l'app parla direttamente col modello che scegli tu, che le
   conversazioni restano sul telefono, e che si può partire gratis.
2. **Partire gratis** — in cima c'è **«Accedi con OpenRouter»**: un tocco, si
   entra (o ci si iscrive) su OpenRouter dal browser e la chiave arriva
   all'app da sola, senza copiare niente (vedi sotto). Sotto resta la strada
   di Gemini: il pulsante apre la pagina della chiave nel
   browser del telefono, dove **l'account Google è già connesso**: nessun
   accesso da rifare. Si tocca *Crea chiave API*, si copia, si torna. Al
   ritorno l'app **guarda gli appunti** e, se trovano qualcosa con la forma di
   una chiave Google, la propone con un tocco: niente da trascrivere. Poi la
   prova davvero contro il provider e dice quanti modelli ha trovato, o il
   motivo vero del rifiuto.
3. **Due permessi** — notifiche e microfono, spiegati per quello che fanno,
   chiesti uno alla volta. Android concede una sola richiesta dopo un rifiuto:
   da quel momento l'app manda alle impostazioni di sistema, invece di
   ripresentare una finestra che non comparirà più. Per documenti e foto non
   serve nessun permesso: il file lo scegli ogni volta tu, e l'app vede solo
   quello.

Chi aggiorna avendo già una chiave configurata non lo vede: per lui il primo
avvio è già passato.

### Perché non c'è un «accedi con Google»

Sarebbe la cosa più comoda e **non è possibile**, non per pigrizia nostra.

- Le chiavi di Google AI Studio si creano a mano nella console di Google;
  **non esiste nessun OAuth né API che permetta a un'app di terzi di farsene
  rilasciare una** per conto dell'utente. Google ha anche chiuso, nel giugno
  2026, l'accesso «Login with Google» che la CLI di Gemini usava.
- L'alternativa, Vertex AI, si autentica contro il progetto Google Cloud **di
  chi sviluppa l'app**, con fatturazione attiva: l'uso finirebbe sul nostro
  conto, non sarebbe gratuito per nessuno.
- E un'app non verificata che chiede l'accesso all'account Google spaventerebbe
  di più di quanto semplifichi, ottenendo in cambio niente di utilizzabile.

Quindi la chiave resta da creare. Quello che si può togliere — trovare la
pagina, capire cosa premere, trascrivere quaranta caratteri — è tolto.

## Partire gratis

### Accedi con OpenRouter: un tocco, nessuna chiave da copiare

È la via più rapida, in cima ai *Modelli gratuiti* e al primo avvio.
OpenRouter offre alle app un accesso
[OAuth con PKCE](https://openrouter.ai/docs/use-cases/oauth-pkce):

1. si tocca **«Accedi con OpenRouter»** e si apre il browser;
2. si entra nel proprio account OpenRouter, o lo si crea, e si conferma;
3. OpenRouter rimanda il browser a `http://localhost:<porta>/callback` — la
   strada che documenta («Localhost callbacks are supported on any port») —
   dove GUZZOBOT ascolta **solo sull'interfaccia di loopback**, quindi dalla
   rete non lo vede nessuno. Il codice si scambia con una chiave dell'utente
   e la pagina offre «Torna a GUZZOBOT».

Mentre l'utente è nel browser un servizio in primo piano tiene sveglia l'app,
altrimenti Android la congelerebbe e il ritorno resterebbe senza risposta.
Lo stato (`state`) viene verificato e il codice vale una volta, per dieci
minuti.

Il modello scelto è **`openrouter/free`**, il router gratuito di OpenRouter:
prende da sé un modello gratuito disponibile e segue il catalogo quando i
gratuiti cambiano. Oggi sono tutti modelli che usano gli strumenti — Nemotron 3
Ultra di NVIDIA, Gemma 4 di Google, Muse Ember di Meta — quindi funzionano
**anche la modalità agente e i connettori**. La quota è **dell'utente**,
50 richieste al giorno e 20 al minuto, e a chi distribuisce l'app non costa
niente. DeepSeek e Qwen su OpenRouter oggi si pagano: restano nell'elenco per
chi aggiunge credito.

### Chat gratuite

Dal menu laterale, o da *Modelli gratuiti*, **«Chat gratuite»** apre le chat
ufficiali — DeepSeek, Qwen Chat, Kimi, Z.ai, Le Chat, ChatGPT, Gemini, Copilot —
in una scheda del browser sopra l'app (Custom Tabs): è il browser
dell'utente, quindi chi è già entrato con il suo account non deve rientrare.
Se si scrive la domanda nella schermata, toccando una chat viene copiata
negli appunti.

GUZZOBOT **non** parla con quelle chat al posto dell'utente: farlo vorrebbe
dire fingersi il loro sito e aggirarne le protezioni e i termini, si
romperebbe a ogni loro aggiornamento e metterebbe a rischio gli account. Le
risposte quindi restano nella loro pagina.

### Le chiavi gratuite

*Impostazioni › Modelli gratuiti* esiste perché l'app senza una chiave non
parla con niente, e questo è un muro brutto al primo avvio.

Una precisazione che va fatta subito, però: **il gratuito senza chiave, nel
cloud, non esiste** — chi regala calcolo senza identificare nessuno viene
svuotato in ore. Quello che si abbrevia qui è l'iscrizione, non la credenziale:
per ogni provider c'è il pulsante che apre la pagina giusta, il campo in cui
incollare, e poi l'app chiede da sé a `/models` quali modelli esistono davvero.
Nessuna carta di credito, in nessuno dei casi.

| Provider | Cosa dà di gratuito | Verificato su |
|---|---|---|
| **Google AI Studio (Gemini)** | I modelli Flash in chat, **gratis** e senza carta; l'unico gratuito che **vede** le immagini. **Generarle no.** Sul piano gratuito i dati sono usati per migliorare i prodotti Google | [listino Gemini](https://ai.google.dev/gemini-api/docs/pricing) |
| **Groq** | Piano gratuito senza carta, trascrizione audio inclusa. I limiti non sono pubblicati: stanno nella console | [FAQ fatturazione Groq](https://console.groq.com/docs/billing-faqs) |
| **OpenRouter** | I modelli col suffisso `:free` e il router `openrouter/free` — 20 richieste al minuto, 50 al giorno. Si collega anche con «Accedi con OpenRouter», senza copiare la chiave | [limiti OpenRouter](https://openrouter.ai/docs/api-reference/limits) |
| **Z.ai (GLM)** | **Solo** GLM-4.7-Flash, GLM-4.5-Flash e GLM-4.6V-Flash. GLM-5.3-Flash si paga, nonostante il nome | [listino Z.ai](https://docs.z.ai/guides/overview/pricing) |
| **Mistral** | Piano «Free» attivo di default, senza carta. I limiti stanno nel pannello | [attivazione Studio](https://docs.mistral.ai/getting-started/quickstarts/studio/activate-and-generate-api-key) |
| **Pollinations** | **Immagini senza alcuna chiave**: una alla volta, 45 secondi d'attesa, col logo, a un indirizzo pubblico | [documentazione API](https://github.com/pollinations/pollinations/blob/master/APIDOCS.md) |
| **Ollama** | Senza chiave, ma vuole un computer acceso nella stessa rete | — |

**Cerebras c'era e non c'è più.** I suoi documenti dicono che non esiste più
una quota a costo zero rinnovabile, e che i cinque dollari di prova arrivano
solo dopo aver inserito un metodo di pagamento. In una sezione che promette
«nessuna carta di credito» non può starci, quindi resta fra i provider ma
fuori dai gratuiti.

L'avviso in cima alla schermata non si chiude, e dice cosa si rompe davvero in
GUZZOBOT, non un generico "sono più lenti": i limiti al minuto e al giorno che
un obiettivo dell'agente brucia in fretta; le immagini che solo Gemini accetta;
la generazione di immagini, che gratis esiste solo con Pollinations — nemmeno
Gemini la dà, le fa pagare tutte — e la lettura ad alta voce, che gratis non
esiste da nessuna parte; il tool calling
irregolare, che può far sbagliare agente e connettori; e dove accade, i prompt
usati per addestrare.

Nel selettore dei modelli ogni voce gratuita porta l'etichetta *gratuito*, come
già accade per *vede le immagini*. E al primo avvio senza nessuna chiave la
schermata di benvenuto manda qui, invece di mostrare un elenco di provider
vuoti.

Due cose che questa sezione **non** fa, per scelta: non include endpoint
"senza registrazione" trovati in giro — sono quasi sempre rivendita della
capacità di qualcun altro, possono registrare i prompt e spariscono senza
preavviso — e non contiene una chiave dello sviluppatore, che verrebbe estratta
dall'APK il primo giorno. I piani gratuiti chiudono: **GitHub Models è stato
ritirato il 30 luglio 2026**, e metà dei siti che elencano le "API gratuite" lo
pubblicizza ancora.

## Area di lavoro: far lavorare GUZZOBOT sui file

Oltre a rispondere, GUZZOBOT può **leggere e scrivere file**. Il modello non
tocca nulla da solo: chiede uno strumento, l'app lo esegue e gli restituisce il
risultato. Gli strumenti sono cinque — elencare, leggere, scrivere (più file in
una volta), eliminare, cercare — e richiedono un modello che supporti i *tool
calls*: DeepSeek, OpenAI, Groq e Mistral lo fanno.

Due aree possibili, in **Impostazioni → Area di lavoro**:

- **Cartella del telefono.** La scegli col selettore di sistema (Storage Access
  Framework) e il permesso è persistente: resta valido dopo il riavvio. L'app
  non vede niente fuori da quell'albero, e i percorsi con `..` vengono rifiutati.
- **Repository GitHub.** Serve un token fine-grained con permesso di scrittura
  sui contenuti. Legge l'albero e i file (oltre 1 MB passa dai blob) e scrive
  **un solo commit** anche quando il modello cambia più file insieme: blob →
  albero → commit → spostamento del branch, con la Git Data API.

### Chi decide

Di default **ogni scrittura o eliminazione passa da una conferma**, con il
percorso e l'anteprima del contenuto. Dalla finestra puoi consentire la singola
operazione, rifiutarla, oppure dire *"consenti sempre in questa chat"* — che
vale solo per la conversazione in corso. In Impostazioni c'è anche
l'interruttore **"Lascialo operare in autonomia"**, che toglie la conferma
ovunque: letture e ricerche non la chiedono mai, perché non cambiano niente.

### Modalità agente

L'interruttore **Agente**, accanto al composer, cambia il modo di lavorare: il
messaggio non è una domanda ma un **obiettivo**. L'agente esplora, decide,
agisce, controlla il risultato e corregge, da solo, finché non dichiara di aver
finito (`agent_finish`), si blocca e chiede (`agent_blocked`), o esaurisce il
tetto di sicurezza: **60 passi, 40 giri di modello, 25 minuti**, con stop
immediato dalla freccia del composer. Quattro errori di fila lo fermano: se
qualcosa non torna, insistere non serve. Ogni operazione resta nella
conversazione, quindi il registro di cosa ha fatto è la chat stessa.

Due accorgimenti perché le corse lunghe restino sensate: i risultati più
vecchi degli strumenti vengono abbreviati nella richiesta (gli ultimi otto
passi restano per intero), e se il modello smette di agire senza concludere
viene richiamato all'ordine, al massimo tre volte.

### Verificare il lavoro: la CI come banco di prova

Sul telefono non esistono shell né compilatore, quindi un agente di codice non
potrebbe provare quello che scrive. La via d'uscita è il cloud: con un'area di
lavoro GitHub l'agente ha anche gli strumenti `git_branch`, `ci_run`,
`ci_status` e `pr_open`, e il flusso che gli viene chiesto di seguire è:

1. crea un branch, così il ramo principale resta intatto;
2. scrive le modifiche (un solo commit per gruppo di file);
3. avvia il workflow con `ci_run`;
4. aspetta l'esito con `ci_status` — l'attesa avviene nell'app, non facendo
   spendere al modello un giro per volta — e riceve conclusione, lavori falliti
   e **le righe utili dei log**, non migliaia di righe;
5. se è rosso corregge e ripete; a verde apre la pull request.

Il token GitHub deve avere i permessi **Contents: read & write**, **Pull
requests: read & write** e **Actions: read & write**; il workflow deve
prevedere `workflow_dispatch`.

### Compiti pianificati

In **Impostazioni → Compiti pianificati** si danno a GUZZOBOT obiettivi
ricorrenti — "ogni mattina controlla i commit nuovi e dimmi se la build è
rotta". Girano con WorkManager, sopravvivono al riavvio e lasciano il risultato
in una conversazione, con una notifica alla fine.

Due limiti dichiarati: Android garantisce la **frequenza** (minimo 15 minuti),
non l'orario esatto, e col telefono in Doze slitta; un worker viene fermato
dopo **dieci minuti**, quindi il budget di un compito pianificato è più stretto
(25 passi, 8 minuti) e, se non basta, l'agente lo dice e si riprende dall'app.

Di default un compito pianificato è **in sola lettura**: legge, analizza e
riferisce. Il permesso di scrivere e committare è un interruttore per singolo
compito, perché lì nessuno è davanti allo schermo a dare conferme.

### Lavorare in background

Con **"Continua a lavorare in background"** attivo, una risposta lunga o una
serie di operazioni proseguono a schermo spento, con una notifica persistente.
Il limite non è dell'app ma di Android: un servizio di tipo `dataSync` ha **sei
ore ogni ventiquattro**, poi il sistema chiama `onTimeout()` e va fermato.
Un agente che lavora col telefono spento non è possibile da un'app Android:
servirebbe un server.

## Accesso al web in tempo reale

Un modello sa solo quello che ha letto fino al giorno del suo addestramento: di
quello che è successo dopo non sa nulla, e se non glielo si dice lo inventa.
Per questo GUZZOBOT gli dà due strumenti, che usa da sé quando la domanda
riguarda fatti recenti — notizie, prezzi, orari, meteo, risultati, versioni:

- **`web_search`** cerca e restituisce titoli, indirizzi ed estratti;
- **`web_fetch`** apre una pagina e ne restituisce il testo e i link. Le pagine
  lunghe arrivano a pezzi da 12.000 caratteri, e il modello chiede il seguito.

Nel prompt c'è anche **la data e l'ora di oggi**: senza, un modello crede di
vivere nel giorno in cui l'hanno addestrato, e cerca «le ultime notizie» di un
anno fa. Nella chat si vede cosa sta facendo («Cerco sul web: …», «Leggo …») e
cercare non chiede conferme: è come aprire una pagina nel browser. Vale nella
chat, nella modalità agente, nei compiti pianificati e in Voce.

### Senza registrarsi

**Funziona appena installata, senza account né chiavi.** La ricerca predefinita
è **Firecrawl senza chiave**: cerca nel web intero (anche tra le notizie, e
filtra per ultimo giorno, settimana, mese o anno) con una semplice richiesta,
senza nessuna registrazione. I risultati arrivano nel paese del telefono. Se
Firecrawl non risponde, si ripiega su **Wikipedia**, anche questa senza chiave.

Firecrawl senza chiave ha un tetto giornaliero **per rete** (per indirizzo IP),
di cui non pubblica le cifre: per un uso personale basta, ma due telefoni sulla
stessa rete se lo dividono.

### Espandi le ricerche (facoltativo)

In **Impostazioni › Accesso al web › Espandi le ricerche** c'è una sezione
chiusa, per chi vuole più ricerche. Ogni chiave gratuita si aggiunge alle
altre, e GUZZOBOT le usa in quest'ordine: **prima le chiavi, poi Firecrawl
senza chiave, poi Wikipedia**. Quando un motore finisce la quota o rifiuta la
chiave, va in pausa (10 minuti se chiede solo di rallentare, 6 ore se la quota
è finita) e si passa da soli al successivo; il modello sa quale ha usato.

| Motore | Gratis | Carta di credito |
|---|---|---|
| **Exa** | 10 $ di credito al mese, circa 2.500 ricerche | no |
| **Tavily** | 1.000 ricerche al mese | no |
| **LangSearch** | una quota ogni giorno, riparte a mezzanotte UTC | no |
| **Firecrawl** (con account) | 1.000 crediti al mese, circa 500 ricerche | no |
| **Brave Search** | 5 $ di credito al mese, circa 1.000 ricerche | **sì**, per attivarlo |

Il pulsante **«Prova una ricerca»** dice subito quale motore ha risposto.
Le cifre vengono dalle pagine ufficiali:
[Firecrawl senza chiave](https://www.firecrawl.dev/blog/firecrawl-keyless-launch),
[limiti di Firecrawl](https://docs.firecrawl.dev/rate-limits),
[prezzi di Exa](https://exa.ai/pricing),
[crediti di Tavily](https://docs.tavily.com/documentation/api-credits),
[prezzi di Brave](https://api-dashboard.search.brave.com/documentation/pricing).
Il grounding con Google Search di Gemini, invece, non rientra nel piano gratuito,
e le API di ricerca di Bing e Google sono chiuse.

### Privacy

Le pagine si aprono **dal telefono**, senza passare da altri servizi. Le parole
cercate vanno a Firecrawl (o al motore della chiave che hai messo) e, se serve,
a Wikipedia. GUZZOBOT non apre mai gli indirizzi della rete
di casa (router, stampanti, `localhost`), nemmeno dopo un reindirizzamento: il
controllo avviene sull'indirizzo a cui ci si collega davvero. Si apre solo
`http` e `https`, e non i file del telefono.

## Parlare, invece di scrivere

GUZZOBOT usa il **motore di sintesi di Android** e il suo riconoscimento
vocale: non costano niente, non consumano crediti e su molti telefoni
funzionano anche senza rete. Per una conversazione parlata è la scelta giusta,
non il ripiego.

**Lettura automatica** (*Impostazioni › Voce*): la risposta viene letta
**mentre arriva**, una frase alla volta, invece che alla fine. Aspettare la
fine renderebbe tutto a scatti; leggere una frase troncata a metà suonerebbe
sbagliato — quindi si legge solo ciò che è concluso, e l'ultimo pezzo alla
chiusura.

Quello che si legge non è il markdown grezzo: i blocchi di codice vengono
**annunciati e non sillabati** («blocco di codice»), di un link si legge il
testo e non l'indirizzo, titoli, asterischi ed elenchi spariscono, le tabelle
si annunciano. E «3.5» resta un numero, non due frasi.

### Voce

Dal pannello laterale — **Voce** — o toccando il microfono in
chat, si apre una schermata
che non ha niente da leggere e niente da premere: dice solo **di chi è il
turno** — *ti ascolto*, *ci penso*, *sto leggendo* — perché parlando è l'unica
cosa che serve sapere. Mentre ascolta vedi scorrere quello che sta capendo.

Il giro va avanti da solo: parli, risponde, torna ad ascoltare. Non si preme
niente fra un turno e l'altro.

**E la puoi interrompere parlandoci sopra.** Il microfono resta aperto *anche
mentre legge*: appena ha capito tre parole tue, tace e ti ascolta — senza
aspettare che finisca la frase.

Qui c'è un problema vero da risolvere, e vale raccontarlo: il microfono sente
anche l'altoparlante. Senza un controllo, GUZZOBOT trascriverebbe sé stesso e
si interromperebbe da solo a ogni frase. Per questo quello che il microfono
sente viene confrontato con quello che sta leggendo in quel momento: se le
parole combaciano — anche storpiate, come il riconoscimento fa con l'eco — si
ignora. A decidere sono le parole, mai il semplice inizio di una voce: la
prima voce che il microfono sente è sempre quella dell'altoparlante. Ne
servono almeno tre, in maggioranza diverse da quelle lette, perché un rumore
trascritto come «ah» non deve troncare una risposta. E quando lo interrompi,
le parole sue rimaste in testa alla tua frase vengono tolte prima di
mandarla.

Non è infallibile: con l'altoparlante a volume alto niente lo è. Per questo
**un tocco sullo schermo zittisce comunque**, ed è un modo che non può
sbagliare. E chi preferisce la vecchia regola può spegnere l'interruzione
vocale dalla schermata stessa: allora si aspetta la fine, come prima.

Dalle impostazioni scegli **lingua, voce, velocità e tono** fra quelli
installati sul telefono. Le voci non sono elencate col nome del motore —
`it-it-x-kda-local` non aiuta nessuno a scegliere — ma per **lingua, qualità e
se funzionano offline**, con le migliori in cima e un'icona per **sentire
ciascuna prima di prenderla**.

**Se la voce di serie è brutta** — e su molti telefoni lo è — le impostazioni
dicono quale motore stai usando e portano dove si rimedia: *Scarica altre
voci* apre l'installatore delle voci del motore attivo, *Impostazioni di
Android* la schermata dove si cambia motore, e se il motore di Google non c'è
compare un pulsante per installarlo: è quello con le voci neurali.

Non è un link solo, è una scala: l'azione ufficiale di Android, poi le
impostazioni di sistema (che non fanno parte dell'API pubblica e su qualche
telefono mancano), poi il Play Store, poi il browser. Si prova la migliore e
si scende finché una funziona; se non ne funziona nessuna l'app lo dice,
invece di lasciarti con un pulsante che non fa niente. Resta disponibile
anche la voce via API (`/audio/speech`), per chi vuole una qualità diversa e
accetta di pagarla.

## Multimodale: come funziona davvero

Una app non può rendere multimodale un modello che non lo è. `deepseek-chat` e
`deepseek-reasoner` **accettano solo testo**: non vedono immagini, non sentono
audio, non generano immagini. GUZZOBOT risolve il problema instradando ogni
modalità al modello capace e riportando il risultato nella conversazione, così
puoi allegare qualsiasi cosa qualunque sia il modello in chat.

In **Impostazioni → Multimodale** assegni quattro ruoli:

> Nota sui modelli DeepSeek: `deepseek-chat` e `deepseek-reasoner` sono stati
> ritirati. I preset ora puntano a **`deepseek-flash`** (DeepSeek-V4.1-Flash) e
> **`deepseek-v4-pro`**; il primo **vede le immagini**, quindi con quello le
> foto vanno dirette al modello in chat senza passare da un modello-ponte.

| Ruolo | A cosa serve | Esempi |
| --- | --- | --- |
| Legge immagini e PDF scansionati | descrive le foto, fa OCR delle pagine | `gpt-4o`, `qwen/qwen2.5-vl-72b-instruct`, `mistralai/pixtral-large-2411` |
| Trascrive gli audio | note vocali e file audio | `whisper-large-v3-turbo` (Groq), `whisper-1` (OpenAI) |
| Genera immagini | crea immagini dal testo | `gpt-image-1`, `dall-e-3` |
| Legge ad alta voce | sintesi vocale delle risposte | `tts-1`, `gpt-4o-mini-tts` |

Cosa succede quando alleghi qualcosa:

- **Foto o immagine.** Se il modello in chat la vede (riconosciuto dal nome:
  GPT-4o, Pixtral, Qwen-VL, Gemini, Llama 4, `deepseek-flash`…) viene inviata
  direttamente come `image_url`, ridimensionata a 1152px e ruotata secondo
  l'EXIF. Altrimenti la legge un modello che le vede e la sua descrizione entra
  nel messaggio, calcolata una volta sola e salvata. Se non ne hai scelto uno
  nelle impostazioni, l'app lo trova da sola fra i provider configurati,
  preferendo lo stesso provider del modello in chat: con `deepseek-v4-pro`
  attivo, per esempio, l'immagine la legge `deepseek-flash`, stessa chiave.
- **Documento.** PDF, DOCX, XLSX, PPTX, **DOC, XLS, PPT**, testo, markdown,
  CSV, JSON, XML e i formati di codice vengono letti **sul telefono** e il testo
  entra nel messaggio, troncato a 120.000 caratteri. PDFBox per i PDF, lettura
  diretta dello zip XML per i formati Office moderni, un lettore OLE2 scritto
  qui per quelli pre-2007 (vedi sotto). Di un foglio di calcolo si ricostruisce
  ogni scheda riga per riga, col nome della scheda e le celle separate da
  tabulazione; di una presentazione il testo di ogni slide più le note del
  relatore. Se un PDF è scansionato e non contiene testo, le pagine vengono
  renderizzate come immagini e trascritte dal modello vision.
- **Audio.** Registri una nota vocale col microfono o alleghi un file: viene
  trascritto dal modello di trascrizione e il testo entra nel messaggio.
- **Video.** Viene smontato in due parti sul telefono: da 2 a 8 **fotogrammi**
  distribuiti sulla durata e la **traccia audio**, estratta senza
  ricodificarla. I fotogrammi vanno al modello vision in un'unica richiesta (in
  ordine cronologico, così può raccontare cosa accade) o diretti al modello in
  chat se li vede; l'audio va al modello di trascrizione. Nel messaggio
  finiscono entrambi: descrizione del video e parlato. Limiti: 400 MB per file,
  24 MB per la traccia audio da trascrivere.
- **Genera immagine.** Dal menu `+`: il testo nel composer diventa il prompt,
  l'immagine prodotta resta nella conversazione e si condivide da un tocco.
- **Ascolta.** Sotto ogni risposta: usa il modello di voce se configurato,
  altrimenti la sintesi vocale del telefono (gratis e offline).
- **Condividi verso GUZZOBOT.** L'app compare nel menu "Condividi" di Android
  per testo, immagini, PDF, audio e video.

Per non far esplodere i costi, nella richiesta viaggiano al massimo le 8
immagini più recenti (fotogrammi compresi); le più vecchie restano come
riferimento testuale. Descrizioni e trascrizioni si calcolano una volta sola e
restano salvate col messaggio.

## I vecchi formati Office

`.doc`, `.xls` e `.ppt` (Office 97-2003) non sono zip ma contenitori binari
OLE2: un piccolo file system con settori, tabella di allocazione e directory.
GUZZOBOT li legge con un parser scritto per l'app, senza dipendenze aggiuntive
(Apache POI non è utilizzabile su Android):

- **.doc** — il flusso `WordDocument` contiene i caratteri, ma l'ordine vero sta
  nella *piece table* del flusso `Table`, perché Word salva in modo
  incrementale. Il parser la segue pezzo per pezzo, gestendo sia i pezzi a un
  byte (CP1252) sia quelli UTF-16, e ripulisce i caratteri di controllo: fine
  cella, interruzioni, codici di campo. Se la piece table manca, ripiega sul
  testo principale da `fcMin` a `fcMac`.
- **.xls** — il flusso `Workbook` è una sequenza di record BIFF8: nomi delle
  schede dai `BOUNDSHEET`, testi dalla tabella condivisa `SST` (ricomposta
  attraverso i record `CONTINUE`, dove una stringa spezzata riparte con un
  nuovo byte di opzioni), valori dai record `LABELSST`, `LABEL`, `RK`, `MULRK`,
  `NUMBER`, `BOOLERR` e `FORMULA`.
- **.ppt** — albero di record: si leggono solo i container delle slide, si
  saltano i master (che contengono i segnaposto "Click to edit…") e le note
  vengono legate alla slide giusta tramite il loro identificatore.

I test usano `.doc`, `.xls` e `.ppt` **veri**, prodotti dai filtri "MS Office
97" di LibreOffice, più un documento Word costruito con due pezzi in ordine
invertito per verificare la piece table.

## Il resto

- **Chat in streaming**: risposta parola per parola, pulsante di interruzione che
  conserva la parte già ricevuta, rigenerazione, modifica di un tuo messaggio
  (riapre testo e allegati nel composer e taglia la conversazione da lì).
- **Qualsiasi provider compatibile con l'API OpenAI**. Preconfigurati: DeepSeek,
  OpenRouter, Groq, Mistral, xAI, Z.ai, Moonshot, Google AI Studio, Cerebras,
  OpenAI, Ollama in locale — sette dei quali con un **piano gratuito**. Puoi
  aggiungerne altri con nome, base URL e modelli, o premere *Scarica elenco
  modelli*.
- **Blocco "Ragionamento"** richiudibile per i modelli che lo espongono
  (`deepseek-reasoner` e i reasoning su OpenRouter).
- **Markdown renderizzato**: titoli, elenchi, citazioni, link, blocchi di codice
  con etichetta del linguaggio e copia rapida.
- **Pannello laterale** con le voci principali — Nuova chat, **Agente Bot**,
  Code, **Competenze**, Artefatti, Area di lavoro, Compiti, Impostazioni — e le conversazioni divise
  in **Fissate**, **Progetti** e **Recenti**. Una chat si fissa in alto o si
  sposta in un progetto dal suo menù; i progetti si creano dal pannello e,
  eliminandoli, le conversazioni tornano fra le recenti invece di sparire.
- **Code** è la sezione per chi scrive codice, non una chat: sfoglia l'area di
  lavoro (cartella o repository), apre i file in monospazio selezionabile,
  avvia un workflow e ne legge l'esito, e da qualsiasi punto manda l'agente a
  lavorare su quel file preciso, che gli arriva come contesto dell'obiettivo.
- **Artefatti** raccoglie quello che GUZZOBOT produce: file scritti (con il
  link al commit su GitHub o il percorso nella cartella), immagini generate,
  audio e pull request aperte. Un tocco apre l'elemento dove si trova.
- **Agente Bot** è il posto da cui si comanda l'agente: stato dell'area di
  lavoro, lancio di un obiettivo, tetto di sicurezza (passi e minuti),
  autonomia, lavoro in background e compiti pianificati.
- **Storico conversazioni** con ricerca, rinomina, condivisione, cancellazione.
- **Testo selezionabile**: tieni premuto su una domanda o una risposta per
  prendere solo il pezzo che ti serve, con la barra di copia di Android. I
  blocchi di codice hanno anche il loro pulsante di copia.
- **Indietro per gradi**: il tasto indietro (o il gesto) chiude prima il
  pannello laterale, poi ferma una risposta in corso, poi riporta all'elenco
  delle conversazioni conservando la bozza nel composer; solo dalla schermata
  iniziale, e dopo un avviso, chiude l'app.
- **Apertura** con il nome, il glifo e il copyright, che svanisce sulla chat; un
  tocco la salta.
- **Connettori** collega server MCP remoti e ne mostra gli strumenti; **Privacy
  e autorizzazioni** raccoglie host, permessi e pulsanti per revocare.
- **Impostazioni**: prompt di sistema, temperatura, token massimi, messaggi di
  contesto, tema chiaro/scuro/sistema, visibilità del ragionamento.

## Creare e modificare immagini

Il pulsante *Genera un'immagine* nel foglio degli allegati fa due cose, e
sceglie da sé quale: **senza allegati** crea un'immagine dal testo che hai
scritto; **con una foto allegata** modifica quella, secondo il testo — «falla
diventare notte», «togli lo sfondo». Il gesto è lo stesso.

Le due strade tecniche però sono diverse, e vale saperlo perché cambia chi può
farle:

- **Creare** passa da `/images/generations`, l'endpoint compatibile con l'API
  OpenAI: funziona con i modelli immagine di Gemini, con `gpt-image-1` di
  OpenAI e con `grok-2-image` di xAI — **tutti a pagamento**. L'unico
  davvero gratuito è **Pollinations**, che non chiede nemmeno una chiave.
- **Modificare** quella strada non la può fare: accetta solo testo. Serve l'API
  nativa di Google, che prende prompt e immagine insieme — quindi la modifica
  è possibile solo con Gemini, e **solo con la fatturazione attiva**.

> **Una correzione.** Fino alla 5.2 questo documento diceva che Gemini
> generava immagini gratis, e l'app sceglieva da sé un suo modello immagini
> appena salvavi la chiave. Era sbagliato: la
> [pagina dei prezzi di Google](https://ai.google.dev/gemini-api/docs/pricing)
> dà **tutti** i suoi modelli di immagini fuori dal piano gratuito, e quello
> che l'app proponeva (`gemini-2.5-flash-image`) è stato dismesso il 2 ottobre
> 2026. Da lì venivano i `503` che sembravano un sovraccarico perenne. Ora
> l'app non sceglie mai da sola un motore a pagamento: con una chiave Gemini
> il ruolo immagini va su Pollinations, e i modelli di Gemini restano
> selezionabili a mano da chi la fatturazione ce l'ha.

Delle due forme di richiesta che Google espone l'app prova la corrente e, se
risponde che non esiste, la precedente. E l'immagine nella risposta non viene
cercata a un indirizzo fisso: si attraversa il JSON raccogliendo i blocchi che
dichiarano di essere immagini, così uno spostamento di campo non rompe tutto.

Il risultato finisce in chat e in **Artefatti**, con il modello che l'ha
prodotto.

**Ripiego gratuito** (*Impostazioni › Multimodale*, spento di default): quando
il modello scelto è sovraccarico o ha esaurito la quota del giorno, l'immagine
viene creata con Pollinations invece di restituire un errore. È spento di
proposito — il risultato porta il logo del servizio e sta a un indirizzo
pubblico, e non è una cosa da far succedere alle spalle di chi usa l'app —
e quando scatta te lo dice, con il nome di chi ha prodotto davvero l'immagine
anche in Artefatti.

Il ripiego distingue due cose che si somigliano: *riprovare con lo stesso*
(sovraccarico) e *cercare altrove* (sovraccarico **o** quota finita). Una
chiave sbagliata o un prompt rifiutato non rientrano in nessuna delle due:
cambiare provider non li aggiusta, e provarci nasconderebbe il motivo vero.
Alle modifiche non si applica: quelle le sa fare solo l'API nativa di Google.

### Senza nessuna chiave: Pollinations

In *Modelli gratuiti* c'è **Pollinations**, l'unico generatore di immagini che
non chiede niente: nessun account, nessuna chiave, si tocca *Usa adesso* e
funziona. Non è un endpoint compatibile con l'API OpenAI ma una GET il cui
percorso *è* il prompt, quindi ha una sua strada nel codice.

Quello che dà in cambio di niente, per intero: **una richiesta alla volta per
indirizzo IP, almeno 45 secondi fra una e l'altra**; **massimo 768×768** (una
misura più grande viene riportata nei limiti conservando le proporzioni); il
**logo del servizio stampato sopra**; e un indirizzo **pubblico** — il risultato
viene messo in cache e chiunque abbia quell'URL rivede la stessa immagine.
Quando il servizio risponde «troppo in fretta», l'app riporta quanti secondi
aspettare invece di un errore generico. E non modifica immagini: per quello
serve Gemini.

Un provider di sole immagini non compare fra i modelli di chat e non viene
impostato come modello attivo: conversarci non si può.

### L'agente le può creare da sé

La generazione di immagini non è più soltanto un pulsante: è uno **strumento**
che il modello può decidere di usare nel mezzo di un lavoro — scrivere
l'articolo e produrne la copertina senza che nessuno cambi schermata. Vale
nella chat con gli strumenti attivi, per l'Agente Bot e per i compiti
pianificati.

Lo strumento compare **solo se un modello per le immagini è configurato e
utilizzabile**: offrirne uno che fallisce a ogni chiamata sprecherebbe un passo
del budget dell'agente a ogni tentativo. Non passa dalla finestra di conferma,
perché non tocca i tuoi file né il repository; quanto può costare lo limita il
tetto di sicurezza, che conta i passi.

## Competenze (Skills)

*Pannello laterale › Competenze*, o *Impostazioni › Competenze*. Una competenza
è un modo di lavorare con un nome: la tocchi, si applica alla conversazione
aperta, e le sue istruzioni si aggiungono al tuo prompt di sistema — **non lo
sostituiscono**. Chi ha scritto «rispondi sempre in dialetto» nelle
impostazioni non se lo vede cancellare da una competenza, e una competenza non
può dire al modello di ignorare chi usa l'app.

Quindici già pronte, divise per ambito:

- **Scrittura** — Correttore di bozze (corregge senza riscrivere), Riscrivi più
  chiaro, Email professionale.
- **Studio** — Spiega da zero, Schede di studio (domanda/risposta da incollare
  in qualunque app di ripasso), Traduci e spiega.
- **Codice** — Revisione del codice (cerca i difetti veri, non lo stile),
  Spiega questo codice, Scrivi i test, Messaggio di commit.
- **Casa e ufficio** — Leggi questo documento (bollette, contratti: cosa dicono
  in pratica), Dalla foto alla lista, Verbale di riunione.
- **Analisi** — Riassunto strutturato, Analizza i dati.

### Caricate dal modello, non solo scelte a mano

Una competenza si può ancora applicare dal menù, ma quando gli strumenti sono
attivi **è il modello a caricarsela** quando riconosce il lavoro. Funziona come
un indice: gli strumenti dichiarano *quali* competenze esistono e a cosa
servono, poche righe ciascuna, e solo quando ne carica una riceve le istruzioni
per esteso — mettere tutto nel prompt costerebbe a ogni messaggio, anche quando
non serve niente. La competenza caricata **resta applicata** alla conversazione,
così non va ricaricata a ogni turno.

Richiede un modello che sappia usare gli strumenti. Dove non li sa usare,
l'elenco delle competenze torna nel prompt di sistema e il modello può
suggerirtene una.

Ognuna ha il suo segno nell'elenco — scelto per quello che fa — e una
competenza scritta a mano eredita quello del suo ambito. Ognuna si può
**modificare**, comprese quelle fornite con l'app: il testo
giusto per un lavoro lo conosce chi quel lavoro lo fa. Si possono scriverne di
nuove, disattivare quelle che non servono e cancellarle — e una predefinita
cancellata non torna al prossimo aggiornamento.

Una precisazione, perché il nome è lo stesso di Claude ma la cosa non è
identica: **qui una competenza è istruzioni, non un programma**. In Claude una
skill può portarsi dietro degli script; su un telefono no, e fingere il
contrario darebbe competenze che sembrano funzionare e non fanno niente. Quando
serve eseguire davvero qualcosa, la strada è l'agente con la CI di GitHub, che
c'è già. Il vantaggio resta grosso e vale su qualunque modello, anche gratuito,
perché non chiede niente di speciale al modello: è la differenza fra chiedere
«correggi» e ottenere una correzione fatta come si deve.

## Catalogo dei connettori

*Impostazioni › Catalogo connettori*. Invece di cercare un indirizzo e
incollarlo, si scorre un elenco e si tocca *Aggiungi*. Ogni indirizzo è
verificato sulla documentazione del fornitore, e sono tutti sul trasporto
«streamable HTTP», il solo che il client dell'app sa parlare: un server che
espone soltanto il vecchio HTTP+SSE non funzionerebbe e non viene spacciato per
pronto.

Accanto a ogni connettore c'è un monogramma colorato, non il logo del
servizio: i marchi sono dei rispettivi proprietari, ciascuno con le sue regole
d'uso, e impacchettarli nell'APK significherebbe ridistribuirli. Scaricarli
all'avvio sarebbe peggio — una chiamata a dieci domini solo per disegnare un
elenco, e un elenco grigio quando si è offline. La tinta si ricava dal nome,
quindi resta la stessa a ogni avvio.

**Pronti subito** — un token da incollare, o niente

| Connettore | Cosa dà | Serve | Verificato su |
|---|---|---|---|
| **Zapier** | Gmail, Calendar, Slack, Fogli, Drive e migliaia di app | un token | [docs.zapier.com](https://docs.zapier.com/mcp/overview) |
| **GitHub** | Repository, issue, PR, ricerca nel codice | un token (quello dell'area di lavoro viene riusato) | [github-mcp-server](https://github.com/github/github-mcp-server) |
| **DeepWiki** | La documentazione di qualunque repository pubblico | **niente** | [docs.devin.ai](https://docs.devin.ai/work-with-devin/deepwiki-mcp) |
| **Hugging Face** | Modelli, dataset, spazi | un token | [huggingface.co/blog](https://huggingface.co/blog/building-hf-mcp) |
| **Apify** | Estrazione dati dal web | un token | [docs.apify.com](https://docs.apify.com/platform/integrations/mcp) |
| **Tally** | Moduli e risposte (server in beta) | un token | [developers.tally.so](https://developers.tally.so/api-reference/mcp) |

**Con accesso nel browser**

| Connettore | Autenticazione | Verificato su |
|---|---|---|
| **Notion** | Solo OAuth | [developers.notion.com](https://developers.notion.com/guides/mcp/get-started-with-mcp) |
| **Linear** | OAuth 2.1 con registrazione dinamica, **oppure** un token | [linear.app/docs](https://linear.app/docs/mcp) |
| **Stripe** | OAuth, **oppure** una chiave «agent» | [docs.stripe.com](https://docs.stripe.com/mcp) |
| **Sentry** | Solo OAuth | [mcp.sentry.dev](https://mcp.sentry.dev/) |

Dove il fornitore accetta entrambe le strade, l'app offre anche *Usa un token*.
Non è un ripensamento: il giro di OAuth passa per la registrazione dinamica
del client e per il ritorno dal browser, e se lì qualcosa si inceppa un token
resta una strada che funziona. Un test blocca i dieci indirizzi verificati,
così se una riga cambia è una scelta e non una svista.

**Zapier è la via d'uscita da quel lucchetto**, e per questo sta in cima: un
token solo e dentro ci sono Gmail, Calendar, Slack, Fogli e migliaia di altre
app, perché l'accesso a ciascuna lo tiene Zapier. Il suo URL vale come una
password — chi ce l'ha può eseguire le azioni che hai configurato.

## Connettori (MCP)

Un connettore è un server [MCP](https://modelcontextprotocol.io) remoto: gli
strumenti che espone si aggiungono a quelli dell'app e il modello li può usare
nella stessa conversazione in cui legge i tuoi file. Si gestiscono da
*Impostazioni › Connettori*.

- **Si aggiunge** con nome, indirizzo `https://…`, intestazione di
  autenticazione (di norma `Authorization`, il `Bearer ` lo mette l'app) e
  token. Alla conferma GUZZOBOT fa la stretta di mano, chiede l'elenco degli
  strumenti e lo mostra; se qualcosa non va, il motivo resta scritto sotto il
  connettore invece di sparire in un messaggio fugace.
- **Il token è custodito come le chiavi API**, cifrato dal Keystore: nella
  pagina non ricompare mai, si può solo sostituire.
- **Un interruttore per connettore** lo esclude senza cancellarlo, insieme a
  tutti i suoi strumenti.
- **I nomi vengono resi univoci** (`mcp_<connettore>__<strumento>`), così due
  server che espongono entrambi `search` non si pestano i piedi.
- **I permessi valgono anche qui**: se il server dichiara uno strumento di sola
  lettura (`readOnlyHint`) GUZZOBOT lo esegue senza chiedere; tutti gli altri
  passano per la stessa finestra di conferma delle scritture sui file, con
  nome, argomenti e i pulsanti *Consenti* / *Consenti sempre* / *Rifiuta*.
- **Valgono in chat e per l'agente**, compresi i compiti pianificati, che però
  restano sotto il loro tetto di sicurezza.

Un limite onesto: i server MCP **stdio**, quelli che si avviano con `npx` o
`uvx`, qui non esistono e non possono esistere — un'app Android non lancia
processi di altri programmi. Servono i server remoti, che è anche l'unica forma
sensata da un telefono. Senza connettori l'app funziona esattamente come prima:
nessuna delle due cose dipende dall'altra.

### Le firme del pensiero di Gemini 3

Un dettaglio che vale la pena conoscere, perché senza non funziona niente. I
modelli Gemini 3 agganciano a ogni chiamata di strumento una *firma del
pensiero*, e al giro successivo la pretendono indietro **identica**: se manca,
rifiutano l'intera conversazione con un `400 · Function call is missing a
thought_signature`. Un client che decodifica `tool_calls` in una struttura
fissa la perde per strada, e da quel momento nessuno strumento funziona più —
né le immagini, né l'area di lavoro, né i connettori.

GUZZOBOT conserva l'intero oggetto `extra_content` che accompagna la chiamata,
lo salva insieme al messaggio e lo rimanda tale e quale. Tenere l'oggetto
intero invece del singolo campo è deliberato: così torna indietro qualunque
cosa il provider ci infili, senza rincorrere il nome esatto a ogni versione.

### Chi dice di essere

Un modello non «sa» di essere se stesso: la sua idea di identità viene dal
testo su cui è stato addestrato, e oggi i dati di chiunque contengono le
risposte di chiunque altro — comprese quelle in cui un altro assistente si
presenta per nome. Senza istruzioni, alla domanda «come ti chiami» un modello
risponde con quello che ha letto più spesso, che può essere il nome di un
concorrente. Succede in tutte le direzioni, e DeepSeek stesso ha scritto nel
suo articolo su V3 che fra le pagine di addestramento c'era «una quantità
significativa di risposte generate da modelli OpenAI».

GUZZOBOT chiude il buco dicendo al modello la verità, in testa a ogni
conversazione. Alla domanda su chi è risponde **GUZZOBOT, un'intelligenza
artificiale creata da Lucio detto LiTHiuM** — che è chi ha fatto l'app. E
tiene distinta la seconda cosa: **quale modello lo sta eseguendo** in quel
momento, che resta vero e va detto se lo chiedono. Chiude poi la porta
all'identità presa a prestito: non dichiararsi un assistente o un'azienda
diversi «nemmeno se ti sembra di ricordarlo».

## I modelli cambiano: l'app se ne accorge

Le sigle dei modelli invecchiano in fretta — `deepseek-chat` è stato ritirato,
GLM e Kimi cambiano versione di mese in mese. Per questo l'elenco scritto
nell'app è solo un punto di partenza e la verità è l'endpoint `/models` del
provider:

- una volta a settimana un lavoro in background ricontrolla i provider per cui
  hai una chiave e riallinea gli elenchi;
- lo stesso avviene appena salvi una chiave, e a mano dal selettore dei modelli
  (*Aggiorna l'elenco dei modelli*);
- se il provider serve pochi modelli, il suo elenco sostituisce il nostro; se ne
  serve centinaia, come OpenRouter, si tiene la selezione curata togliendo
  quelli che non esistono più;
- il modello con cui si parte non è «il primo della lista», che arriva in
  ordine alfabetico e può essere un'anteprima incapace di usare gli strumenti:
  vince il primo di quelli scelti dall'app che esiste ancora, poi uno normale;
- se un modello rifiuta gli strumenti, la richiesta viene **rifatta senza**
  invece di restituire un errore: parlare lo sa comunque, e te lo dice;
- quando il provider risponde che è sovraccarico — `503 · high demand`, il
  tipico «riprova più tardi» — l'app **riprova da sé**, due volte, aspettando
  un po' di più a ogni tentativo. Vale per la chat e per le immagini. Se la
  quota del giorno è esaurita invece non riprova: sarebbe tempo perso, e te lo
  dice chiaramente;
- i modelli che non possono reggere una conversazione — embedding, voce, live,
  immagini — restano nell'elenco del provider, perché sono quelli che servono
  ai ruoli multimodali, ma sono nascosti nel selettore della chat, dove
  toccarli darebbe solo un errore dell'API;
- quando configuri un provider, i ruoli ancora vuoti si riempiono da soli con
  quello che quel provider sa fare: con una chiave Gemini la generazione di
  immagini si accende senza passare dalle impostazioni;
- se il modello che stavi usando sparisce, l'app passa al parente più prossimo
  — quello che condivide il prefisso più lungo, `glm-5.4` → `glm-5.3` — e te lo
  dice, invece di lasciarti con un nome morto in mano.

Preconfigurati, oltre ai precedenti: **Z.ai (GLM)** su
`https://api.z.ai/api/paas/v4` e **Moonshot (Kimi)** su
`https://api.moonshot.ai/v1` — con chiavi della piattaforma cinese il dominio è
`api.moonshot.cn`. I nomi dei modelli che trovi preimpostati valgono finché il
primo aggiornamento non li corregge con quelli veri.

## Privacy e autorizzazioni

*Impostazioni › Privacy e autorizzazioni* non è una pagina di promesse: è
l'elenco di cosa esce, cosa resta e chi ha il permesso di fare cosa, con i
pulsanti per revocare.

- **Dove vanno le richieste**: gli host configurati, uno per uno, con il motivo
  per cui ci si parla (il provider di una chiave, un connettore, il repository).
  Non c'è nessun altro indirizzo, e nessun server di Anthropic: il traffico in
  chiaro (HTTP) è permesso soltanto verso `localhost` e `10.0.2.2`, per usare
  Ollama o LM Studio sulla propria macchina.
- **Cosa resta sul telefono**: quante conversazioni e quanti megabyte di
  allegati sono salvati. Il testo dei documenti viene estratto qui, non altrove.
- **Autorizzazioni di sistema**: microfono, notifiche e la cartella di lavoro,
  ciascuna col suo stato. La cartella si revoca da qui, il resto rimanda alle
  impostazioni di Android.
- **Chi decide**: l'interruttore dell'autonomia e il numero di connettori
  attivi, con la scorciatoia per gestirli.
- **Dimenticare**: cancellare tutte le conversazioni, o tutte le chiavi e i
  token dei connettori in un colpo.

Le chiavi API e i token dei connettori stanno in
`EncryptedSharedPreferences`, cifrate con una chiave custodita dal Keystore
hardware ed escluse dai backup. Gli allegati vivono nella cartella privata
dell'app.

## Primo avvio

1. Apri **Impostazioni** dal pannello laterale.
2. Scegli il provider, per esempio **DeepSeek**, incolla la chiave API
   (<https://platform.deepseek.com/api_keys>) e premi **Salva e usa**.
3. Per la multimodalità aggiungi la chiave di almeno un provider con modelli
   vision/whisper — **Groq** è la via più economica per la trascrizione,
   **OpenRouter** per i modelli vision — e assegna i ruoli in
   **Impostazioni → Multimodale**.

Il nome del modello è testo libero: se il provider pubblica un modello nuovo
basta aggiungerlo all'elenco del provider, senza aggiornare l'app.

## Compilare

Serve una JDK 17+ e l'SDK Android (`platforms;android-35`, `build-tools;35.0.0`).

```bash
cd android
echo "sdk.dir=/percorso/android-sdk" > local.properties
./gradlew test assembleRelease   # APK in app/build/outputs/apk/release/
```

L'APK di release viene firmato con la chiave in `keystore/`, o con quella di
debug se la chiave non c'è (così il progetto compila anche per chi clona senza
di essa). La minificazione R8 è spenta di proposito: PDFBox, Room e
kotlinx.serialization usano la reflection e qui non c'è un dispositivo su cui
verificare lo shrinking, quindi un APK di 21 MB è preferibile a una sorpresa a
runtime.

Con `./gradlew -Pstandalone assembleRelease` esce invece **GUZZOBOT bis**
(`com.lucio.guzzobot.standalone`): una copia con dati suoi che si installa
accanto a quella normale senza toccarla, per provare una versione senza
rischiare chat e chiavi.

Se l'app va in crash, al lancio successivo mostra per prima cosa il rapporto,
prima di leggere impostazioni o database: così si vede il motivo anche quando
cadrebbe a ogni apertura. Lo stesso vale se l'avvio stesso non riesce.

In alternativa, su GitHub: **Actions → Build GUZZOBOT APK → Run workflow**, poi
scarica l'artifact `guzzobot-apk`.

## Struttura

```
android/app/src/main/java/com/lucio/guzzobot/
├─ GuzzoBotApp.kt          Application + container delle dipendenze
├─ MainActivity.kt         edge-to-edge, tema, intent di condivisione
├─ data/
│  ├─ model/               provider, piani gratuiti, chiavi, impostazioni
│  ├─ local/               Room: conversazioni, messaggi, allegati
│  ├─ prefs/               DataStore (impostazioni) + chiavi cifrate
│  ├─ agent/               ciclo, budget, prompt, strumenti, immagini
│  ├─ mcp/                 connettori MCP: client, nomi, catalogo
│  ├─ skills/              competenze: catalogo e composizione del prompt
│  ├─ workspace/           cartella locale, repository GitHub, Actions, strumenti
│  ├─ files/               import allegati, estrazione testo, PDF e video→immagini
│  │  └─ office/           lettore OLE2 e parser .doc, .xls, .ppt
│  ├─ media/               registratore, player, sintesi vocale di sistema
│  ├─ remote/              chat in streaming, vision, whisper, immagini
│  │                       (creazione e modifica), voce
│  └─ repo/                ChatRepository
├─ service/                servizio in primo piano per il lavoro in background
├─ work/                   compiti pianificati con WorkManager
└─ ui/
   ├─ theme/               palette crema/terracotta, tipografia serif
   ├─ onboarding/          primo avvio: chiave guidata e permessi
   ├─ chat/                chat, composer, allegati, drawer, ViewModel
   ├─ markdown/            parser e renderer markdown
   └─ settings/            impostazioni, ruoli multimodali, provider, modelli
                           gratuiti, competenze, catalogo, connettori, privacy
```

## Personalizzare

- **Nome e icona**: `app_name` in `res/values/strings.xml`; il marchio è
  `res/drawable-nodpi/logo_mark.png` (splash e intestazione del pannello) e
  `res/mipmap-*/ic_launcher_foreground.png` (icona), su fondo
  `ic_launcher_background` in `res/values/colors.xml`.
- **Colori**: `ui/theme/Color.kt` e `Theme.kt`.
- **Provider preconfigurati**: `data/model/Models.kt`.
- **Modelli riconosciuti come vision**: `ModelCapabilities` in
  `data/model/Attachment.kt` (o attiva l'interruttore nelle impostazioni).

## Limiti noti

Le tabelle markdown sono mostrate come testo semplice. Un video viene capito dai
fotogrammi e dal parlato, non fotogramma per fotogramma: movimenti rapidi tra
due campioni possono sfuggire. L'audio viene sempre trascritto, non inviato come
forma d'onda ai modelli che accettano audio nativo. Dei vecchi formati Office si
estrae il testo, non la formattazione: di un `.xls` si perdono formule (resta il
valore calcolato) e formati numerici, di un `.ppt` la disposizione delle forme.
Dei connettori si parla soltanto MCP su HTTP: i server `stdio` (`npx`, `uvx`)
sono fuori portata per un'app Android, e di un server remoto si usano gli
strumenti, non le sue risorse o i suoi prompt. L'accesso OAuth richiede che il
servizio permetta la registrazione automatica dei client. Una competenza è
istruzioni, non codice eseguibile.
Il web si legge come testo: le pagine che si costruiscono solo con JavaScript
arrivano vuote, e PDF e immagini trovati in rete non si aprono da `web_fetch`.
Nessuna sincronizzazione tra dispositivi, per scelta: se disinstalli l'app, le
conversazioni se ne vanno con lei.
