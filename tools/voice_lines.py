"""The voices of the mod (stage 10): who «speaks», what the line is, and what is heard with it.

Nobody speaks. 0.4.3 read every line with a speech synthesizer, and the owner's playtest asked for it to be cut and never
brought back («неслушабельно»); the mod has no actors, so since 0.4.4 there is no speech in it at all:

- a line of the script — the announcer of «Полночный эфир», the public address, the loudspeaker of the proving ground,
  what Доктор Шелест says in his scenes — is a line of TEXT: it comes into the transcript under the plate «ЭФИР» and
  into the chat, and a short sound of its speaker marks it (`Speaker.carrier`: the studio coming on the air, a horn
  loudspeaker waking in a corridor, the doctor's breath). It stays on the screen for as long as it takes to read;
- what an enemy does with its throat when it changes what it is doing is a sound without words, made of recordings of
  people and animals (tools/sound_sources): a breath, a grunt, a growl, a knock on a pipe. Its caption says what it
  means — «Санитар что-то услышал».

A line has an id (`orderly.spotted`, `announcer.white_block.hint`), a speaker and one or more variants. A variant of a
wordless line is a file (`sounds/voice/orderly/spotted_2.ogg`) and a sound event (`polnoch:voice.orderly.spotted.2`);
every variant has its text (`voice.polnoch.orderly.spotted.2`). The script plays its lines with the action `say`; the
lines of the enemies are their cues (`<voice>.<cue>`), played by the round when an enemy changes what it does.
"""

from __future__ import annotations

import math
from dataclasses import dataclass
from typing import Callable

import numpy as np

import soundlib as sl
from sound_designs import S, add, growl, hall, of, peak, room, weight


@dataclass(frozen=True)
class Speaker:
    """
    Who a line belongs to.

    ru, en      the name in the transcript
    reach       how far the voice carries, blocks; 0 — it is not in the world (the announcer is on everyone's screen)
    positional  the voice comes from the enemy that makes it
    carrier     the sound event that marks a line of text of this speaker; None — the speaker has no lines of text
    """

    ru: str
    en: str
    reach: float
    positional: bool
    carrier: str | None = None


@dataclass(frozen=True)
class Line:
    """
    A line.

    id      `<speaker or voice set>.<what>`
    speaker whose it is
    texts   its variants: (ru, en) — the words of a line of text, or what a wordless sound means
    make    for a wordless line: draws variant n (rng, variant); None — a line of text
    kind    how loud the files of a wordless line are made (soundlib.LOUDNESS)
    """

    id: str
    speaker: str
    texts: tuple[tuple[str, str], ...]
    make: Callable | None = None
    kind: str = "mid"

    @property
    def words(self) -> bool:
        """Whether it is a line of text (and so has no sound of its own)."""
        return self.make is None


SPEAKERS: dict[str, Speaker] = {
    "announcer": Speaker("Диктор", "Announcer", 0.0, False, "air.announcer"),
    "pa": Speaker("Громкая связь", "Public address", 0.0, False, "air.pa"),
    "polygon": Speaker("Динамик", "Speaker", 0.0, False, "air.polygon"),
    "shelest": Speaker("Доктор Шелест", "Doctor Shelest", 32.0, True, "air.shelest"),
    "orderly": Speaker("Санитар", "Orderly", 24.0, True),
    "whisperer": Speaker("Шептун", "Whisperer", 12.0, True),
    "brute": Speaker("Громила", "Brute", 28.0, True),
    "listener": Speaker("Слухач", "Listener", 24.0, True),
    "crawler": Speaker("Ползун", "Crawler", 20.0, True),
    "stoker": Speaker("Кочегар", "Stoker", 32.0, True, "air.stoker"),
    "librarian": Speaker("Библиотекарша", "Librarian", 28.0, True, "air.librarian"),
}

# How long a line of text stays: a moment to notice it, then as fast as subtitles are read, within sane bounds.
READ_LEAD, READ_SPEED, READ_MIN, READ_MAX = 1.2, 17.0, 3.0, 14.0


def reading_seconds(ru: str, en: str) -> float:
    return min(READ_MAX, max(READ_MIN, READ_LEAD + max(len(ru), len(en)) / READ_SPEED))


# --- The script of the trials ----------------------------------------------------------------------------------

def scripted(lines: tuple[tuple[str, str, str], ...]) -> list[Line]:
    return [Line(line_id, line_id.split(".")[0], ((ru, en),)) for line_id, ru, en in lines]


SCRIPT = scripted((
    ("polygon.polygon_0.hint", "Предохранители — на складе и в соседних комнатах. Ищите на полках и столах",
     "The fuses are in the storage and the rooms next to it. Look on shelves and tables"),
    ("polygon.polygon_0.power_on", "Питание восстановлено. Приступайте к погрузке",
     "Power restored. Proceed with the loading"),
    ("polygon.polygon_0.downed", "Испытуемый без сознания. Поднимите его: удерживайте ПКМ рядом",
     "A subject is down. Help them up: hold RMB next to them"),
    ("polygon.polygon_0.scene_intro_speaker1", "Говорит Полигон. Щитовая — по коридору, третья дверь слева",
     "Proving Ground speaking. The switchboard is down the corridor, third door on the left"),
    ("polygon.polygon_0.scene_intro_speaker2", "Не расходитесь. Здесь пока никого нет. Пока",
     "Stay together. Nobody is here yet. Yet"),
    ("announcer.white_block.hint", "Предохранители лежат на столах в комнатах приёмного отделения. Ищите — и не шумите",
     "The fuses lie on tables in the rooms of admission. Look for them — and keep quiet"),
    ("announcer.white_block.fuses", "Три предохранителя. Щитовая — в восточном конце приёмного отделения, у ворот",
     "Three fuses. The switchboard room is at the east end of admission, by the gate"),
    ("announcer.white_block.keycard", "Ключ-карта найдена. Лестница Б — в восточном конце стационара, архив — на втором этаже, в западном",
     "The keycard is found. Stairwell B is at the east end of the wards, the archive is upstairs, at the west end"),
    ("announcer.white_block.downed", "Испытуемый без сознания. Поднимите его: удерживайте ПКМ рядом",
     "A subject is down. Help them up: hold RMB next to them"),
    ("announcer.white_block.tripwire", "Растяжка. Санитары это слышали. Впредь перешагивайте присев — или срезайте",
     "A tripwire. The orderlies heard that. Step over crouching from now on — or cut it"),
    ("announcer.white_block.scene_intro_speaker1", "Добрый вечер. В эфире — „Полночный эфир“. Сегодня в программе — корпус „Белый“, целиком",
     "Good evening. You are watching The Midnight Broadcast. Tonight: the White Block, all of it"),
    ("announcer.white_block.scene_intro_speaker2",
     "Света в корпусе нет. Предохранители — в комнатах приёмного отделения, щитовая — у ворот в стационар",
     "The block has no power. The fuses are in the rooms of admission, the switchboard room is by the gate to the wards"),
    ("announcer.white_block.alarm_speaker",
     "История болезни покидает архив. Выход — в приёмном покое. Короткий путь — лестница А в южном коридоре: дверь на засове, нужна отмычка",
     "The medical record is leaving the archive. The way out is the reception hall. The short way is stairwell A off the south corridor: "
     "its door is bolted, bring a lock pick"),
    ("announcer.white_block.hint_card", "Ключ-карты оставляют на столах: в ординаторской, в сестринской, на посту общей палаты. Ищите",
     "Keycards get left on desks: in the doctors' room, in the nurses' room, at the post of the general ward. Keep looking"),
    ("announcer.white_block.gate", "Следующий номер программы — ключ-карта. Она где-то в стационаре, за воротами. Без неё на лестницу Б не попасть",
     "Next on the programme: the keycard. It is somewhere in the wards, beyond the gate. There is no way onto stairwell B without it"),
    ("announcer.white_hospital.hint",
     "Предохранители — на столах приёмного отделения. Щитовая — у ворот в стационар. И не шумите: здесь не одни санитары",
     "The fuses lie on tables in admission. The switchboard is by the gate to the wards. And keep quiet: the orderlies are not alone here"),
    ("announcer.white_hospital.fuses", "Три предохранителя. Щитки — в щитовой, по одному на этаж",
     "Three fuses. The boxes are in the switchboard room, one for each floor"),
    ("announcer.white_hospital.hint_card", "Ключ-карты оставляют на столах: в ординаторской, в сестринской, у постов. Ищите",
     "Key cards get left on desks: in the doctors' room, the nurses' room, at the posts. Look for it"),
    ("announcer.white_hospital.hint_code",
     "Кодовый замок кабинета заведующего. Порядок кнопок дежурная сестра записала в журнал — он в сестринской, на первом этаже",
     "The code lock of the head's office. The nurse on duty wrote the order of the buttons in her log — it is in the nurses' room, on the ground floor"),
    ("announcer.white_hospital.keycard", "Ключ-карта у вас. Лестница Б — в дальнем конце галереи у палат. Архив и оперблок — на втором этаже",
     "You have the key card. Stairwell B is at the far end of the ward gallery. The archive and the operating block are upstairs"),
    ("announcer.white_hospital.records", "Две истории из архива. Третья — в кабинете заведующего",
     "Two records from the archive. The third is in the head's office"),
    ("announcer.white_hospital.files",
     "Картотека собрана. Теперь — кейс с образцами: он в операционном блоке: в одной из операционных, в реанимации или в предоперационной. "
     "Его ждут в лаборатории, на третьем этаже флигеля",
     "The files are complete. Now the sample case: it is in the operating block, in one of the operating rooms, in intensive care or in the "
     "scrub room. The laboratory on the third floor of the wing is waiting for it"),
    ("announcer.white_hospital.hint_samples",
     "Кейс с образцами — штатив с пробирками на столе: в операционной № 1 или № 2, в реанимации или в предоперационной. Это второй этаж",
     "The sample case is a rack of test tubes on a counter: in operating room 1 or 2, in intensive care or in the scrub room. That is the upper floor"),
    ("announcer.white_hospital.samples",
     "Образцы у вас. Проход во флигель открыт — через комнату охраны: от лестницы Б по коридору мимо подсобки, до конца. "
     "Дальше — лестница флигеля наверх и лаборатория; анализатор — у дальней от двери стены",
     "You have the samples. The passage into the wing is open — through the security room: from stairwell B along the corridor past the "
     "closet, to its end. Then up the wing stairs to the laboratory; the analyzer stands by the wall across from the door"),
    ("announcer.white_hospital.hint_lab",
     "В лабораторию: от лестницы Б по коридору мимо подсобки — в комнату охраны, переход во флигель, лестница флигеля наверх. "
     "Анализатор — у дальней от двери стены лаборатории",
     "To the laboratory: from stairwell B along the corridor past the closet into the security room, the passage to the wing, the wing stairs "
     "up. The analyzer stands by the far wall of the laboratory, across from the door"),
    ("announcer.white_hospital.lift",
     "Анализ пошёл. Выписка — лифтом в морг, он в коридоре лаборатории. Мотор лифта сгорел: кабину спускают вручную, лебёдкой "
     "из машинного отделения у лестницы флигеля. Штурвал от лебёдки механик унёс",
     "The analysis is running. Discharge is by the lift down to the morgue; it is in the lab corridor. Its motor has burnt out: "
     "the cabin is lowered by hand, with the winch in the machine room by the wing stairs. The mechanic took the winch's hand wheel"),
    ("announcer.white_hospital.hint_handwheel",
     "Штурвал лебёдки — в электрощитовой, в комнате лаборантов или в кабинете завлаба. Это третий этаж флигеля",
     "The winch's hand wheel is in the switch room, the lab assistants' room or the lab head's office. That is the third floor of the wing"),
    ("announcer.white_hospital.hint_lift",
     "Машинное отделение — дверь с площадки лестницы флигеля, третий этаж. Штурвал на вал, рычаг тормоза вперёд — и крутите: кабина "
     "идёт, пока крутят. Кто крутит, спускается следом — по лестнице в шахте",
     "The machine room is the door off the landing of the wing stairs, third floor. The hand wheel onto the shaft, the brake lever forward — "
     "and turn: the cabin goes as long as you turn. Whoever turns comes down after it, by the ladder in the shaft"),
    ("announcer.white_hospital.downed", "Испытуемый без сознания. Поднимите его: удерживайте ПКМ рядом",
     "A subject is unconscious. Get them up: hold RMB next to them"),
    ("announcer.white_hospital.tripwire", "Растяжка. Это слышали все. Перешагивайте присев — или срезайте",
     "A tripwire. Everybody heard that. Step over it crouching — or cut it"),
    ("announcer.white_hospital.scene_intro_speaker1",
     "Добрый вечер. В эфире — „Полночный эфир“. Сегодня мы в корпусе „Белый“ — от приёмного покоя до морга",
     "Good evening. You are watching The Midnight Broadcast. Tonight we are in the White Block — from admission down to the morgue"),
    ("announcer.white_hospital.scene_intro_speaker2",
     "Отделение обесточено. Предохранители — в комнатах приёмного отделения, щитовая — у ворот в стационар",
     "The department has no power. The fuses are in the rooms of admission, the switchboard is by the gate to the wards"),
    ("announcer.white_hospital.gate", "Ключ-карта — где-то в стационаре, за воротами. Без неё на лестницу Б не попасть",
     "The key card is somewhere in the wards, past the gate. Without it there is no way up stairwell B"),
    ("pa.white_hospital.scene_announcement_1", "Внимание персоналу. Доктор Шелест, пройдите в стационар. Доктор Шелест…",
     "Attention, staff. Doctor Shelest to the wards, please. Doctor Shelest…"),
    ("pa.white_hospital.scene_announcement_2", "…начинается ночной обход. Пациентам оставаться в постелях",
     "…the night round begins. Patients are to stay in their beds"),
    ("shelest.white_hospital.scene_ward_round_1", "Обход. Всем лечь. Я посмотрю каждую койку",
     "Ward round. Everybody lie down. I will look at every bed"),
    ("shelest.white_hospital.scene_blackout_shelest", "Темнота успокаивает пациентов. А я и так всё слышу",
     "The dark calms the patients. And I can hear everything anyway"),
    ("announcer.white_hospital.scene_blackout_breakers",
     "Рубильники: первый этаж — щитовая у ворот, второй — подсобка у лестницы Б, третий — электрощитовая лаборатории",
     "The breakers: ground floor — the switchboard room by the gate, upper floor — the closet by stairwell B, third floor — the lab's switch room"),
    ("shelest.white_hospital.scene_morgue_chase_1", "Выписка? Я её не подписывал",
     "Discharge? I never signed it"),
    ("announcer.white_wing.hint", "Предохранители лежат на столах в комнатах обоих этажей. Ищите — и не шумите",
     "The fuses lie on tables in the rooms of both floors. Look for them — and keep quiet"),
    ("announcer.white_wing.fuses", "Три предохранителя. Щитовая — в восточном конце первого этажа",
     "Three fuses. The switchboard room is at the east end of the ground floor"),
    ("announcer.white_wing.keycard", "Ключ-карта найдена. Архив — в восточном конце второго этажа",
     "The keycard is found. The archive is at the east end of the upper floor"),
    ("announcer.white_wing.downed", "Испытуемый без сознания. Поднимите его: удерживайте ПКМ рядом",
     "A subject is down. Help them up: hold RMB next to them"),
    ("announcer.white_wing.tripwire", "Растяжка. Санитары это слышали. Впредь перешагивайте присев — или срезайте",
     "A tripwire. The orderlies heard that. Step over crouching from now on — or cut it"),
    ("announcer.white_wing.scene_intro_speaker1", "Добрый вечер. В эфире — „Полночный эфир“. Сегодня в программе — корпус „Белый“, малый флигель",
     "Good evening. You are watching The Midnight Broadcast. Tonight: the White Block, its small wing"),
    ("announcer.white_wing.scene_intro_speaker2", "Света в крыле нет. Предохранители — в комнатах, щитовая — в дальнем конце коридора первого этажа",
     "The wing has no power. The fuses are in the rooms, the switchboard room is at the far end of the ground floor corridor"),
    ("announcer.white_wing.record", "Следующий номер программы — история болезни. Архив на втором этаже заперт на ключ-карту",
     "Next on the programme: the medical record. The archive on the upper floor is locked with a keycard"),
    ("announcer.white_wing.alarm_speaker", "История болезни покидает архив. По тревоге снят замок кладовой — туда из архива ведёт лестница",
     "The medical record is leaving the archive. The alarm has released the lock of the storage — the ladder in the archive leads down there"),
    # Stage 16: «Цех «Ржавчина»» and the Stoker.
    ("announcer.rust_foundry.scene_intro_speaker1",
     "Добрый вечер. В эфире — „Полночный эфир“. Сегодня мы на литейном заводе Института, цех „Ржавчина“. Смена давно ушла",
     "Good evening. You are watching The Midnight Broadcast. Tonight we are at the Institute's foundry, the Rust shop. The shift left long ago"),
    ("announcer.rust_foundry.scene_intro_speaker2",
     "Котёл остыл, ворота в цех заперты. Угольный склад — за котельной: носите уголь в топку первого котла. Ведро гремит — несите присев",
     "The boiler is cold, the gates into the shop are locked. The coal store is behind the boiler hall: carry coal into the firebox of "
     "boiler one. The bucket clanks — carry it crouching"),
    ("announcer.rust_foundry.hint",
     "Уголь — в кучах угольного склада, к северу от коридора котельной. Топка первого котла — в котельном зале, у западной стены",
     "The coal is in the heaps of the coal store, north of the boiler house corridor. The firebox of boiler one is in the boiler hall, "
     "by the west wall"),
    ("announcer.rust_foundry.coal", "Котёл загудел. В цехе есть свет, ворота открыты. И кое-кто проснулся",
     "The boiler is roaring. The shop has power, the gates are open. And somebody woke up"),
    ("announcer.rust_foundry.whistle",
     "Дальше — форма. Три тяжёлые детали лежат на полу литейного зала. Внизу цепляют крюк, кабина крана — на верхних мостках, по пожарной лестнице",
     "Next: the mould. Three heavy flasks lie on the floor of the casting hall. Hook them below; the crane cab is on the top catwalk, up the "
     "fire stairs"),
    ("announcer.rust_foundry.hint_crane",
     "Один цепляет деталь — удерживайте ПКМ на ней. Второй держит пульт в кабине крана: груз идёт, пока держат. Без провожатого внизу — втрое медленнее",
     "One hooks a flask — hold RMB on it. The other holds the console in the crane cab: the load goes while it is held. With nobody guiding "
     "it below, three times slower"),
    ("announcer.rust_foundry.mould", "Форма собрана. Вагранка разгорается — к летку, у восточной стены",
     "The mould is ready. The cupola is firing up — to the tap hole, by the east wall"),
    ("announcer.rust_foundry.hint_pour",
     "Рычаг летка — на площадке у вагранки. Тяните, когда загорится лампа над летком. Раньше — металл плеснёт на вас",
     "The tap lever is on the platform by the cupola. Pull it when the lamp over the tap hole lights. Too early — and the metal splashes you"),
    ("announcer.rust_foundry.key", "Ключ отлит. Он ещё тёплый. Шлюз — в южной стене цеха, проход под антресолью",
     "The key is cast. It is still warm. The airlock is in the south wall of the shop, the way under the mezzanine"),
    ("announcer.rust_foundry.hint_airlock",
     "Шлюз: проход под антресолью, посередине южной стены. Замок — слева от двери, удерживайте ПКМ с ключом",
     "The airlock: the way under the mezzanine, in the middle of the south wall. The lock is left of the door — hold RMB with the key"),
    ("announcer.rust_foundry.airlock", "Шлюз открыт. Тоннель — к воротам. Не останавливайтесь в пару",
     "The airlock is open. The tunnel leads to the gate. Do not stop in the steam"),
    ("announcer.rust_foundry.downed", "Испытуемый без сознания. Поднимите его: удерживайте ПКМ рядом",
     "A subject is unconscious. Get them up: hold RMB next to them"),
    ("announcer.rust_foundry.tripwire", "Растяжка. Слышали все — и в котельной тоже. Перешагивайте присев или срезайте",
     "A tripwire. Everyone heard it — in the boiler house too. Step over crouching or cut it"),
    ("announcer.rust_foundry.pipe",
     "Стук по трубе. Кочегар слышит его по всей сети — и придёт туда, где стучали. Пользуйтесь этим",
     "A knock on a pipe. The Stoker hears it all along the line — and comes to where it was. Use that"),
    ("pa.rust_foundry.scene_shift_1", "Внимание, смена. Котельной — разжечь первый котёл. Литейному — готовить форму",
     "Attention, shift. Boiler house — fire boiler one. Casting shop — prepare the mould"),
    ("stoker.rust_foundry.scene_whistle", "Кто трогал мой котёл… Кто топил без меня…",
     "Who touched my boiler… Who stoked it without me…"),
    ("stoker.rust_foundry.scene_stoking", "Остывает. Всё остывает. Подбросить…",
     "It's cooling. Everything cools. More coal…"),
    ("stoker.rust_foundry.scene_pour", "Плавка без меня? Я слышу, как льётся. Я иду",
     "A pour without me? I hear it running. I'm coming"),
    ("stoker.rust_foundry.scene_steam", "Пар. Пусть будет пар. Вы не видите — а я слышу",
     "Steam. Let there be steam. You can't see — and I can hear"),
    # Stage 17: «Архив «Тишина»» and the Librarian.
    ("announcer.silence_archive.scene_intro_speaker1",
     "Добрый вечер. В эфире — „Полночный эфир“. Мы под городом, в архиве Института. Здесь соблюдают тишину. Все, кто не соблюдал, — тоже здесь",
     "Good evening. You are watching The Midnight Broadcast. We are under the city, in the archive of the Institute. Silence is kept here. "
     "Those who did not keep it are kept here too"),
    ("announcer.silence_archive.scene_intro_speaker2",
     "На столах читален лежат требования с шифрами. Год — это шкаф каталога, буква — ящик. Найдите четыре карточки. Хранилище откроется тому, кто знает, что ищет",
     "Request slips with shelf marks lie on the tables of the reading rooms. The year is the cabinet of the catalogue, the letter is the drawer. "
     "Find four cards. The vault opens to those who know what they are looking for"),
    ("announcer.silence_archive.hint",
     "Каталожный зал — к востоку от читального, по охристой линии. Требования — на столах: в читальнях, у стойки выдачи, в мастерских",
     "The catalogue hall is east of the reading hall, along the ochre line. The slips are on the tables: in the reading rooms, at the issue desk, "
     "in the workshops"),
    ("announcer.silence_archive.cards", "Карточки найдены. В хранилище включают свет и снимают печати. Библиотекарша уже слышит вас",
     "The cards are found. The vault gets its light, the seals come off. The Librarian can hear you already"),
    ("announcer.silence_archive.vault",
     "Она слепа. Полоска под прицелом — это ваша тишина: полная — и она придёт на последний звук, где бы ни была. Ковры и линолеум глушат шаг",
     "She is blind. The line under your crosshair is your silence: when it is full, she comes to the last sound, wherever she is. Runners and "
     "linoleum soften a step"),
    ("announcer.silence_archive.hint_files",
     "Подвижной фонд — в восточной части хранилища. Штурвал ряда сдвигает стеллажи и открывает проход. Дела — с красными ярлыками",
     "The mobile stacks are in the east of the vault. The wheel of a row moves the carriages and opens an aisle. The files have red tags"),
    ("announcer.silence_archive.files", "Все дела у вас. Экспедиция открыта: пневмопочта ждёт. Капсула — одна на всю линию, и её слышно везде",
     "You have all the files. The dispatch is open: the pneumatic post is waiting. One capsule for the whole line — and it is heard everywhere"),
    ("announcer.silence_archive.hint_post",
     "Станции пневмопочты — у стойки выдачи, в отделе обработки и в экспедиции. После каждой капсулы линия набирает давление. Отправили — уходите",
     "The stations of the post are at the issue desk, in the cataloguing room and in the dispatch. After every capsule the line gathers "
     "pressure. Send — and leave"),
    ("announcer.silence_archive.closing", "Дела отправлены. Архив закрывается. Гаснет зал за залом — служебная лестница, красная линия",
     "The files are gone. The archive is closing. The lights go out hall after hall — take the service stairs, the red line"),
    ("announcer.silence_archive.hint_exit",
     "Служебная лестница — из коридора экспедиции, на восток. Наверх, по проходу на юг, снова наверх — и в тоннель",
     "The service stairs are off the dispatch corridor, to the east. Up, south along the passage, up again — and into the tunnel"),
    ("announcer.silence_archive.downed", "Испытуемый без сознания. Поднимите его — и, пожалуйста, тихо",
     "A subject is unconscious. Get them up — and quietly, please"),
    ("announcer.silence_archive.tripwire", "Растяжка в архиве. Бутылки слышно до самого хранилища. Присев — перешагнёте",
     "A tripwire in the archive. The bottles are heard as far as the vault. Crouch to step over"),
    ("announcer.silence_archive.board", "Половица. Светлая, приподнятая — вы её видели. Обходите или ступайте присев",
     "A floorboard. Pale, risen — you saw it. Walk round it or crouch over it"),
    ("announcer.silence_archive.collapse", "Рухнул стеллаж. Треснувший держится, пока рядом тихо",
     "A rack has come down. A cracked one stands as long as it is quiet beside it"),
    ("pa.silence_archive.scene_inventory", "Внимание. Инвентаризация подвижного фонда. Просьба читателям оставаться на местах",
     "Attention. Inventory of the mobile stacks. Readers are kindly asked to stay where they are"),
    ("pa.silence_archive.scene_closing", "Архив закрывается. Просьба соблюдать тишину",
     "The archive is closing. Please keep silent"),
    ("librarian.silence_archive.scene_vault", "Тише… В хранилище — тише… Кто-то дышит в хранилище…",
     "Quiet… In the vault — quiet… Somebody is breathing in the vault…"),
    ("librarian.silence_archive.scene_inventory", "Всё на своих местах. А вы — не на своём",
     "Everything is in its place. And you are not in yours"),
    ("librarian.silence_archive.scene_closing", "Читальный зал закрыт. Верните всё, что взяли. Верните голос",
     "The reading hall is closed. Return everything you took. Return your voice"),
    # «Диктор» on the air (the threat director, stage 7).
    ("announcer.on_air.lull", "Скучно. Зрители переключают канал — добавим огоньку",
     "Boring. The viewers are switching channels — let's liven things up"),
    ("announcer.on_air.peak", "Вот это эфир! Рейтинг ползёт вверх",
     "Now that's a show! The rating is climbing"),
))


# --- What marks a line of text ---------------------------------------------------------------------------------

def air_announcer(rng, variant):
    """The studio comes on the air: the key of a microphone, and for a moment the room behind it."""
    line = sl.bandpass(S("em/mic", 0.0, start=1.0 + variant, length=0.55, tail=0.3), 250.0, 5200.0)
    return sl.mix(S(of(variant, "hand/switch_b", "hand/switch_3", "hand/switch_6"), -6.0), (peak(line, -14.0), 0.03), (weight(-2.0, -14.0), 0.0))


def air_pa(rng, variant):
    """A horn loudspeaker wakes somewhere down a tiled corridor: the relay, a crackle, the line humming."""
    line = sl.mix(S("static/needle_drop", 0.0, start=0.3 + 0.4 * variant, length=0.7, tail=0.3), peak(S("em/room_1", 0.0, start=1.0 + variant, length=0.7, tail=0.3), -18.0))
    spoken = sl.speaker(line, rng, 380.0, 3000.0, 3.0, hiss=0.006, hum=0.0, peak=1500.0)
    return sl.reverb(sl.mix(S("hand/switch_a", -6.0, -6.0), (spoken, 0.03)), 1.8, 0.5, rng, bright=0.4, predelay=0.04, size=2.0)


def air_polygon(rng, variant):
    """The small loudspeaker box on a wall of the proving ground clicks on."""
    line = sl.speaker(S("static/crackle", 0.0, start=0.8 + variant, length=0.45, tail=0.2), rng, 450.0, 2800.0, 2.5, hiss=0.008, hum=0.0, peak=1300.0)
    return sl.reverb(sl.mix(S(of(variant, "hand/switch_2", "hand/switch_5"), -2.0, -3.0), (line, 0.02)), 0.8, 0.3, rng, bright=0.5, size=0.9)


def air_shelest(rng, variant):
    """Доктор Шелест is about to say something: a slow breath in through the nose, a page turned."""
    breath = S(of(variant, "breath/slow_a", "breath/slow_b", "breath/slow_a"), -5.0, start=of(variant, 1.99, 1.93, 3.76), length=1.5, tail=0.5)
    return room(sl.mix(breath, (S(f"paper/book_flip_{variant + 1}", -3.0, -10.0), 0.9)), rng, 0.6, 0.2)


add("air.announcer", air_announcer, "soft", 3, 1.0, 0.0, "Строка эфира", "A line on the air")
add("air.pa", air_pa, "mid", 3, 0.8, 0.0, "Громкая связь", "The public address")
add("air.polygon", air_polygon, "soft", 2, 1.0, 0.0, "Динамик на стене", "The loudspeaker on the wall")
add("air.shelest", air_shelest, "mid", 3, 1.0, 32.0, "Доктор Шелест говорит", "Doctor Shelest speaks")


def air_stoker(rng, variant):
    """The Stoker is about to say something: a wet breath through a scorched throat, his poker grating on the floor."""
    breath = S(of(variant, "breath/heavy_a", "breath/heavy_b", "breath/heavy_c"), -7.0, start=of(variant, 0.4, 0.9, 0.2), length=1.3, tail=0.5)
    return hall(sl.mix(breath, (S("scrape/brick_1", -6.0, -10.0, length=0.9, tail=0.3), 0.4)), rng, 1.2, 0.25)


add("air.stoker", air_stoker, "mid", 3, 1.0, 32.0, "Кочегар говорит", "The Stoker speaks")


def air_librarian(rng, variant):
    """The Librarian is about to say something: a breath drawn in through the teeth, a page put down."""
    draw = sl.bandpass(S(of(variant, "breath/woman", "breath/female", "breath/woman"), -4.0, start=of(variant, 0.2, 0.3, 0.9), length=1.1, tail=0.4), 400.0, 7000.0)
    return hall(sl.mix(draw, (S(of(variant, "paper/page_1", "paper/page_3", "paper/page_2"), -3.0, -6.0, length=0.7), 0.5)), rng, 1.8, 0.35)


add("air.librarian", air_librarian, "mid", 3, 1.0, 28.0, "Библиотекарша говорит", "The Librarian speaks")


# --- What the enemies' throats do -------------------------------------------------------------------------------

def breath(name: str, start: float, length: float, pitch: float = -3.0, gain: float = 0.0, tail: float = 0.25) -> np.ndarray:
    """A stretch of somebody's breathing, a little slower than it was."""
    return S(f"breath/{name}", pitch, gain, start=start, length=length, tail=tail)


def knocks(rng: np.random.Generator, count: int, pitch: float, gap: float, name: str, start: float) -> np.ndarray:
    """Somebody knocks on a water pipe with something hard, and the pipe carries it through the building."""
    parts, at = [], 0.0
    for i in range(count):
        parts.append((S(name, pitch + float(rng.uniform(-0.15, 0.15)), float(rng.uniform(-3.0, 0.0)), start=start, length=0.9, tail=0.5), at))
        at += gap * float(rng.uniform(0.92, 1.08))
    return hall(sl.lowpass(sl.mix(*parts), 3800.0), rng, 1.8, 0.35)


def orderly_idle(rng, variant):
    name, start, length = of(variant, ("slow_a", 0.83, 0.75), ("slow_a", 1.99, 1.5), ("slow_b", 1.93, 1.55), ("slow_a", 3.76, 1.35))
    return room(breath(name, start, length, -4.0), rng, 0.4, 0.15)


def orderly_alert(rng, variant):
    return room(S(f"man/huh_{of(variant, 1, 3, 5, 7)}", -4.0), rng, 0.4, 0.15)


def orderly_investigate(rng, variant):
    return room(sl.mix(S(f"throat/grunt_{of(variant, 1, 4, 6)}", -3.0), (S("throat/nose", -5.0, -6.0), 0.75)), rng, 0.4, 0.15)


def orderly_spotted(rng, variant):
    shout = of(variant, S("man/scream_1", -5.0, length=0.8, tail=0.3), S("man/scream_2", -6.0, length=0.85, tail=0.3),
               sl.mix(S("man/die_4", -5.0), (S("man/hurt_2", -6.0, -3.0), 0.1)), sl.mix(S("man/huh_3", -7.0), (S("man/die_2", -7.0, -3.0), 0.1)))
    return hall(sl.saturate(sl.mix(shout, (S("throat/grunt_7", -5.0, -8.0), 0.02)), 1.6), rng, 1.2, 0.22)


def orderly_chase(rng, variant):
    name, start, length = of(variant, ("sport", 0.1, 1.15), ("heavy_c", 0.4, 1.15), ("sport", 1.32, 1.05), ("heavy_c", 2.6, 1.15))
    run = breath(name, start, length, -3.0, tail=0.15)
    return room(sl.mix(run, (S(f"man/hurt_{(4, 5)[variant % 2]}", -5.0, -7.0), of(variant, 0.5, 0.1, 0.7, 0.3))), rng, 0.4, 0.15)


def orderly_lost(rng, variant):
    out = of(variant, breath("heavy_a", 1.82, 1.0, -4.0), breath("heavy_a", 3.41, 1.2, -4.0), breath("heavy_b", 2.46, 0.75, -4.0))
    return room(sl.mix(S(f"throat/grunt_{of(variant, 2, 8, 9)}", -5.0, -3.0), (out, 0.35)), rng, 0.4, 0.15)


def orderly_search(rng, variant):
    name, start, length = of(variant, ("long_a", 0.57, 1.7), ("long_b", 0.07, 1.7), ("heavy_b", 0.17, 1.6), ("heavy_b", 3.38, 1.5))
    return room(breath(name, start, length, -4.0, tail=0.4), rng, 0.4, 0.15)


def orderly_hiding_search(rng, variant):
    sniff = S("throat/nose", -5.0 - variant)
    return room(sl.mix(sniff, (sniff * 0.8, 0.38), (sniff * 0.9, 0.8), (S("throat/breath", -6.0, -4.0), 1.25)), rng, 0.4, 0.15)


def orderly_found(rng, variant):
    """A laugh, slowed until it is not funny."""
    chuckle = of(variant, S("laugh/male", -8.0, start=0.03, length=1.6, tail=0.3), S("laugh/male", -9.0, start=2.0, length=1.7, tail=0.4))
    return room(chuckle, rng, 0.5, 0.18)


def orderly_give_up(rng, variant):
    return room(breath(*of(variant, ("heavy_b", 0.17, 1.5), ("long_a", 0.57, 1.5), ("long_b", 0.07, 1.4)), -2.0, -2.0, tail=0.7), rng, 0.4, 0.15)


def orderly_grab(rng, variant):
    return room(sl.saturate(sl.mix(S(of(variant, "man/attack_3", "man/die_3"), -5.0), (S(f"throat/grunt_{of(variant, 9, 2)}", -5.0), 0.08)), 1.5), rng, 0.4, 0.15)


def orderly_stunned(rng, variant):
    return room(S(of(variant, "man/hurt_1", "man/die_1"), -3.0), rng, 0.4, 0.15)


def orderly_roll_call(rng, variant):
    return knocks(rng, 3, -5.0 - variant, 0.42, "metal/vs_hit_9", 0.075)


def orderly_roll_answer(rng, variant):
    return knocks(rng, 2, -1.0 - variant, 0.3, "metal/vs_hit_13", 0.065)


def rustle(variant: int, length: float = 1.3, gain: float = 0.0) -> np.ndarray:
    return S(of(variant, "paper/page_1", "paper/page_2", "paper/page_3", "paper/riffle_2"), -3.0, gain, start=of(variant, 0.3, 0.5, 0.2, 0.1), length=length, tail=0.3)


def shelest_idle(rng, variant):
    return room(sl.mix(rustle(variant), (breath("slow_b", 1.93, 1.4, -6.0, -8.0), 0.3)), rng, 0.6, 0.2)


def shelest_alert(rng, variant):
    """The pages stop."""
    return room(sl.mix(S(of(variant, "paper/book_close", "paper/lid_snap", "paper/book_place_1"), -3.0), (breath("long_a", 0.0, 0.5, -6.0, -6.0), 0.25)), rng, 0.6, 0.2)


def shelest_investigate(rng, variant):
    tap = S(f"paper/pencil_{variant + 1}", -3.0)
    return room(sl.mix(tap, (tap * 0.8, 0.5), (tap * 0.9, 0.95)), rng, 0.6, 0.2)


def shelest_spotted(rng, variant):
    """A long breath drawn in, far too calm."""
    name, start, pitch = of(variant, ("long_a", 0.56, -5.0), ("long_b", 0.06, -6.0), ("slow_a", 1.99, -4.0))
    return hall(sl.mix(sl.fade(breath(name, start, 1.6, pitch, tail=0.5), 0.15, 0.0), (rustle(variant, 0.6, -10.0), 0.0)), rng, 1.2, 0.22)


def shelest_chase(rng, variant):
    return room(S("laugh/male", -11.0, start=of(variant, 2.0, 0.03, 2.9), length=1.8, tail=0.5), rng, 0.6, 0.2)


def shelest_lost(rng, variant):
    return room(of(variant, S("cough/short", -6.0, start=0.05, length=0.7, tail=0.2), S("cough/sick", -6.0, start=0.08, length=1.1, tail=0.3)), rng, 0.6, 0.2)


def shelest_search(rng, variant):
    tap = S(f"paper/tap_{variant % 2 + 1}", -4.0, length=0.3)
    return room(sl.mix(tap, (tap * 0.8, 0.6), (tap, 1.2), (breath("slow_a", 1.99, 1.4, -6.0, -6.0), 0.2)), rng, 0.6, 0.2)


def shelest_hiding_search(rng, variant):
    sniff = S("throat/nose", -8.0)
    return room(sl.mix(S(f"cloth/move_{variant + 1}", -6.0), (sniff, 0.5), (sniff * 0.8, 1.0)), rng, 0.6, 0.2)


def shelest_found(rng, variant):
    return room(sl.mix(S("laugh/male", -11.0, start=of(variant, 0.03, 2.0), length=1.3, tail=0.4), (S("paper/book_close", -4.0, -6.0), 1.25)), rng, 0.6, 0.2)


def shelest_give_up(rng, variant):
    return room(sl.mix(breath(of(variant, "long_b", "long_a"), of(variant, 0.07, 0.57), 1.9, -6.0, tail=0.8), (rustle(variant + 1, 0.8, -8.0), 1.2)), rng, 0.6, 0.2)


def shelest_breaker(rng, variant):
    return room(S(f"throat/grunt_{of(variant, 8, 3)}", -8.0), rng, 0.6, 0.2)


def shelest_grab(rng, variant):
    """«Тише»: a hush through the teeth."""
    hush = sl.bandpass(S("air/hiss_1", 0.0, start=0.05, length=1.3, tail=0.6), 1800.0, 7500.0)
    hush = hush * sl.env_points(len(hush), [(0, 0), (0.12, 1), (0.7, 0.7), (1.3, 0)])
    return room(sl.mix(hush, (S("throat/breath", -7.0, -6.0), of(variant, 1.0, 0.0))), rng, 0.6, 0.2)


def whisperer_whisper(rng, variant):
    """Breath right behind the ear, and its own echo a step behind it."""
    name, start, pitch = of(variant, ("female", 0.2, 2.0), ("woman", 0.0, 0.0), ("girl", 1.0, -2.0), ("female", 2.6, 0.0), ("woman", 2.4, 2.0))
    voice = sl.fade(sl.highpass(breath(name, start, 1.5, pitch, tail=0.5), 700.0), 0.1, 0.0)
    late = np.concatenate([np.zeros(sl.samples(0.09)), voice * 0.3])
    return sl.reverb(sl.mix(voice, late), 1.0, 0.3, rng, bright=0.7, size=1.0)


def whisperer_steal(rng, variant):
    out = sl.highpass(breath("woman", of(variant, 0.0, 1.6), 0.8, 2.0, tail=0.35), 500.0)
    return sl.reverb(sl.mix(S(of(variant, "air/swish_4", "air/slash"), -2.0, -3.0), (peak(out, -2.0), 0.12)), 1.0, 0.3, rng, bright=0.7, size=1.0)


def pig(name: str, start: float, length: float, pitch: float = -9.0, gain: float = 0.0) -> np.ndarray:
    """A boar, slowed until it stands as high as a doorway."""
    return S(f"beast/{name}", pitch, gain, start=start, length=length, tail=0.2)


def brute_alert(rng, variant):
    return room(sl.mix(pig("pig_snort", of(variant, 0.2, 0.71, 2.73), 0.55, -9.0), weight(-6.0, -8.0)), rng, 0.5, 0.2)


def brute_roar(rng, variant):
    body = sl.mix(pig("pig_scream", 0.0, 1.5, -13.0 + variant), (S("beast/growl_2", -4.0, -4.0, start=0.2, length=1.5, tail=0.5), 0.05),
                  (S("man/scream_1", -12.0, -6.0, length=1.5, tail=0.5), 0.0), weight(-7.0, -4.0, hard=True))
    return hall(sl.saturate(body, 2.0), rng, 1.4, 0.3)


def brute_chase(rng, variant):
    return room(sl.mix(growl(rng, 1.0, variant, -7.0), (pig("pig_d", of(variant, 0.74, 2.36, 3.05), 0.5, -10.0, -4.0), 0.35)), rng, 0.5, 0.2)


def brute_lost(rng, variant):
    return room(sl.mix(pig("pig_snort", of(variant, 3.44, 4.44), 0.55, -11.0), (breath("heavy_a", 1.82, 0.9, -9.0, -4.0), 0.3)), rng, 0.5, 0.2)


def brute_stunned(rng, variant):
    return hall(pig(of(variant, "pig_squeal_a", "pig_squeal_c"), of(variant, 0.0, 0.62), 1.2, -11.0), rng, 1.2, 0.25)


def listener_clicks(count: int, gap: float, stretch: float):
    def make(rng, variant):
        parts, at, step = [], 0.0, gap * (1.0 + 0.08 * variant)
        for i in range(count):
            click = sl.mix(S("perc/wood_click_pp_1", 5.0 - 0.4 * (i % 5), length=0.06), S("perc/claves_pp1", 1.0, -8.0, length=0.05))
            parts.append((click * float(rng.uniform(0.75, 1.0)), at))
            at += step
            step *= stretch
        return room(sl.mix(*parts), rng, 0.6, 0.25)
    return make


def listener_spotted(rng, variant):
    """The clicks run together into a rattle: a ratchet is the same sound."""
    rattle = S("perc/ratchet1_fast", of(variant, -4.0, -6.0), start=0.3, length=1.1, tail=0.2)
    return hall(sl.mix(rattle * sl.env_points(len(rattle), [(0, 0.4), (0.25, 1), (1.1, 0.6)]), (S("throat/grunt_3", -6.0, -8.0), 0.0)), rng, 1.0, 0.22)


def crawler_alert(rng, variant):
    spit = S("beast/cat_attack", -7.0 + variant, start=0.14, length=0.6, tail=0.2)
    return room(sl.mix(spit, (S("air/hiss_2", -5.0, -8.0, length=0.6, tail=0.3), 0.05)), rng, 0.5, 0.2)


def crawler_spotted(rng, variant):
    """A cat that means it, slowed: a screech with a throat behind it."""
    yowl = S(of(variant, "beast/cat_mad_c", "beast/cat_mad_b"), -6.0, start=of(variant, 1.25, 2.41), length=of(variant, 1.0, 0.8), tail=0.2)
    return hall(sl.saturate(sl.mix(yowl, (S("beast/cat_attack", -9.0, -4.0, start=0.14, length=0.5, tail=0.15), 0.0)), 1.8), rng, 1.1, 0.25)


def crawler_flee(rng, variant):
    whine = S("beast/cat_howl", -5.0, start=of(variant, 0.9, 2.0), length=0.9, tail=0.4)
    return room(sl.mix(S("air/hiss_2", -6.0, -3.0, length=0.7, tail=0.3), (whine * sl.db(-4.0), 0.1)), rng, 0.5, 0.2)


def poker(rng: np.random.Generator, variant: int, gain: float = -6.0) -> np.ndarray:
    """The Stoker's poker: iron dragged on the floor, struck now and then."""
    return sl.mix(S(of(variant, "scrape/brick_1", "scrape/brick_2", "scrape/unpleasant_3"), -5.0, gain, length=0.9, tail=0.3),
                  (S(of(variant, "metal/vs_hit_6", "metal/vs_hit_8"), -7.0, gain - 4.0, length=0.6), 0.5))


def stoker_idle(rng, variant):
    return hall(sl.mix(breath(of(variant, "heavy_a", "heavy_b", "heavy_c"), of(variant, 0.2, 1.1, 0.6), 1.3, -8.0), (poker(rng, variant, -10.0), 0.3)), rng, 1.2, 0.22)


def stoker_alert(rng, variant):
    return hall(sl.mix(S(f"throat/grunt_{of(variant, 4, 6, 9)}", -9.0), weight(-7.0, -10.0)), rng, 1.2, 0.22)


def stoker_investigate(rng, variant):
    return hall(sl.mix(breath(of(variant, "heavy_b", "heavy_c"), of(variant, 0.5, 1.4), 1.0, -9.0), (poker(rng, variant, -6.0), 0.2)), rng, 1.2, 0.22)


def stoker_spotted(rng, variant):
    """A roar from a throat full of ash, and the poker swung against the iron."""
    body = sl.mix(pig("pig_scream", 0.1, 1.4, -14.0 + variant), (S("beast/growl_2", -6.0, -4.0, start=0.2, length=1.4, tail=0.5), 0.05),
                  (S("metal/anvil_2", -8.0, -6.0, length=1.0), 0.15), weight(-8.0, -4.0, hard=True))
    return hall(sl.saturate(body, 2.2), rng, 1.6, 0.3)


def stoker_chase(rng, variant):
    return hall(sl.mix(growl(rng, 1.0, variant, -9.0), (breath("heavy_a", of(variant, 1.0, 2.2, 3.1), 0.8, -10.0, -3.0), 0.3)), rng, 1.2, 0.22)


def stoker_lost(rng, variant):
    return hall(sl.mix(pig("pig_snort", of(variant, 1.6, 3.9), 0.6, -12.0), (poker(rng, variant, -9.0), 0.4)), rng, 1.2, 0.22)


def stoker_search(rng, variant):
    return hall(sl.mix(S("throat/nose", -9.0, -4.0), (poker(rng, variant + 1, -8.0), 0.3)), rng, 1.2, 0.22)


def stoker_hiding_search(rng, variant):
    """The poker rapped against a locker door."""
    return hall(sl.mix(S(of(variant, "metal/vs_hit_10", "metal/vs_hit_13"), -6.0, -2.0, length=0.8), (S("throat/grunt_7", -9.0, -8.0), 0.35)), rng, 1.2, 0.22)


def stoker_found(rng, variant):
    return hall(sl.mix(S(f"throat/grunt_{of(variant, 2, 5)}", -10.0), (S("metal/anvil_1", -9.0, -8.0, length=0.8), 0.1)), rng, 1.2, 0.22)


def stoker_give_up(rng, variant):
    return hall(sl.mix(breath(of(variant, "long_a", "long_b"), of(variant, 0.3, 0.8), 1.6, -9.0), (poker(rng, variant, -12.0), 0.8)), rng, 1.2, 0.22)


def stoker_breaker(rng, variant):
    """He turns a valve: the wheel screeches, the steam bursts, he grunts."""
    return hall(sl.mix(S(of(variant, "metal/ratchet_harsh_2", "metal/ratchet_harsh_3"), -7.0, -2.0, length=0.7),
                       (sl.bandpass(S("air/hiss_1", -3.0, -6.0, length=1.2, tail=0.5), 800.0, 9000.0), 0.5),
                       (S("throat/grunt_8", -9.0, -6.0), 0.1)), rng, 1.2, 0.22)


def stoker_stunned(rng, variant):
    return hall(sl.saturate(pig(of(variant, "pig_squeal_a", "pig_squeal_c"), of(variant, 0.0, 0.62), 1.2, -13.0), 1.6), rng, 1.4, 0.26)


def shush(rng: np.random.Generator, seconds: float, sharp: float = 1.0, gain: float = 0.0) -> np.ndarray:
    """«Тс-с-с»: a tongue against the teeth, then the air let out between them, for as long as she pleases."""
    air = sl.bandpass(S("air/hiss_1", of(int(rng.integers(0, 3)), 2.0, 0.5, 3.5), start=float(rng.uniform(0.1, 0.4)), length=seconds, tail=seconds * 0.5), 2200.0, 9500.0)
    air = air * sl.env_points(len(air), [(0, 0), (0.05, 1), (seconds * 0.4, 0.75), (seconds, 0)])
    tick = S("hand/pop_1", 6.0, -14.0 + 4.0 * sharp, length=0.06)
    return sl.mix(tick, (air * sl.db(gain - 2.0), 0.02))


def beads(rng: np.random.Generator, count: int, gain: float = -14.0) -> np.ndarray:
    """Her keys and her spectacles on their chain, as she turns her head."""
    parts, at = [], 0.0
    for i in range(count):
        parts.append((S(f"metal/keys_{1 + i % 3}", 3.0 + float(rng.uniform(-0.5, 0.5)), gain, length=0.25, tail=0.1), at))
        at += float(rng.uniform(0.12, 0.3))
    return sl.mix(*parts)


def librarian_idle(rng, variant):
    """She goes her round: pages turned over without looking, a breath now and then."""
    pages = S(of(variant, "paper/page_2", "paper/page_1", "paper/book_flip_2"), -3.0, -4.0, length=0.9, tail=0.3)
    return hall(sl.mix(pages, (breath(of(variant, "slow_a", "slow_b", "woman"), of(variant, 0.3, 0.6, 0.4), 1.1, -4.0, -10.0), 0.5)), rng, 1.6, 0.3)


def librarian_hush(rng, variant):
    """Short and sharp; long and patient; twice, the second a warning; hardly a breath, right behind you."""
    if variant % 4 == 2:
        return hall(sl.mix(shush(rng, 0.35, 1.4), (shush(rng, 0.95, 1.0, 1.0), 0.5)), rng, 1.8, 0.34)
    return hall(shush(rng, of(variant, 0.75, 1.5, 0.0, 1.1), of(variant, 1.2, 0.5, 0.0, 0.2)), rng, 1.8, of(variant, 0.34, 0.4, 0.34, 0.2))


def librarian_alert(rng, variant):
    return hall(sl.mix(beads(rng, 2), (breath(of(variant, "scared_a", "frightened"), of(variant, 0.1, 0.2), 0.5, -5.0, -4.0), 0.15)), rng, 1.4, 0.28)


def librarian_investigate(rng, variant):
    return hall(sl.mix(shush(rng, 0.6, 1.4), (S("cloth/move_1", -3.0, -6.0, length=0.6), 0.2), (beads(rng, 2, -17.0), 0.35)), rng, 1.4, 0.28)


def librarian_spotted(rng, variant):
    """She has you: the hush torn into a scream."""
    scream = sl.mix(S(of(variant, "beast/cat_howl", "beast/cat_mad_c"), -7.0, length=1.3, tail=0.5), (S("breath/girl", -3.0, -6.0, length=1.0, tail=0.4), 0.0),
                    (cluster_scream(rng, variant), 0.02))
    return hall(sl.saturate(scream, 1.8), rng, 2.0, 0.34)


def cluster_scream(rng: np.random.Generator, variant: int) -> np.ndarray:
    """Glass and a drawn bow over her scream: what silence sounds like when it breaks."""
    return sl.mix(S(of(variant, "cymbal/bow_3", "cymbal/bow_4"), 3.0, -8.0, start=0.5, length=1.2, tail=0.5), (S(of(variant, "glass/bfh_fall_2", "glass/bfh_fall_3"), 2.0, -12.0, length=0.9), 0.1))


def librarian_chase(rng, variant):
    return hall(sl.mix(shush(rng, 0.5, 1.4, 1.0), (shush(rng, 0.8, 1.0), 0.45), (breath(of(variant, "sport", "scared_b", "girl"), of(variant, 0.5, 0.4, 0.8), 0.9, -3.0, -5.0), 0.2)), rng, 1.4, 0.28)


def librarian_lost(rng, variant):
    return hall(sl.mix(breath(of(variant, "slow_b", "long_b"), of(variant, 0.9, 0.4), 1.0, -4.0, -4.0), (beads(rng, 3, -16.0), 0.3)), rng, 1.6, 0.3)


def librarian_search(rng, variant):
    """Her hands go over the spines of the books, one after another."""
    spines = sl.mix(*[(S(f"paper/tap_{1 + i % 2}", -2.0 + (i % 3), -4.0, length=0.15), 0.13 * i) for i in range(6 + variant)])
    return hall(sl.mix(spines, (S("throat/nose", -2.0, -8.0), 0.9)), rng, 1.5, 0.28)


def librarian_hiding_search(rng, variant):
    """Knuckles on a locker, politely."""
    return hall(sl.mix(*[(S("knock/large", 3.0, -4.0 - i, length=0.35), 0.24 * i) for i in range(3)], (shush(rng, 0.7, 0.4, -4.0), 0.9)), rng, 1.5, 0.28)


def librarian_found(rng, variant):
    return hall(sl.mix(breath(of(variant, "frightened", "scared_a"), of(variant, 0.0, 0.3), 0.7, -7.0, -2.0), (shush(rng, 0.5, 1.2), 0.3)), rng, 1.5, 0.3)


def librarian_give_up(rng, variant):
    return hall(sl.mix(breath(of(variant, "long_a", "slow_a"), of(variant, 0.6, 0.2), 1.6, -4.0, -4.0), (S(of(variant, "paper/book_close", "paper/book_place_1"), -3.0, -8.0, length=0.5), 1.1)),
                rng, 1.7, 0.32)


def librarian_scatter(rng, variant):
    """A book out of her armful, the covers eased open."""
    return hall(sl.mix(S(of(variant, "cloth/move_2", "cloth/move_4"), -2.0, -8.0, length=0.6), (S(of(variant, "paper/book_flip_3", "paper/book_flip_1"), -2.0, -3.0, length=0.6), 0.3)),
                rng, 1.4, 0.26)


def librarian_stunned(rng, variant):
    return hall(sl.mix(S(of(variant, "beast/cat_mad_b", "beast/cat_howl"), -5.0, -2.0, length=1.0, tail=0.4), (beads(rng, 4, -12.0), 0.1)), rng, 1.6, 0.3)


def sounds(voice: str, table: dict[str, tuple[Callable, int, str, str, str]]) -> list[Line]:
    """The cues of an enemy's throat: cue → (what draws it, how many variants, how loud, what it means in ru and en)."""
    return [Line(f"{voice}.{cue}", voice, tuple((ru, en) for _ in range(variants)), make, kind) for cue, (make, variants, kind, ru, en) in table.items()]


# The cues of an enemy's voice: what the round plays when the enemy changes what it does (RoundSound, EnemyCue).
ORDERLY = sounds("orderly", {
    "idle": (orderly_idle, 4, "soft", "Санитар сопит", "An orderly breathes through his nose"),
    "alert": (orderly_alert, 4, "mid", "Санитар что-то услышал", "An orderly heard something"),
    "investigate": (orderly_investigate, 3, "mid", "Санитар идёт проверить", "An orderly goes to check"),
    "spotted": (orderly_spotted, 4, "loud", "Санитар кого-то увидел!", "An orderly has seen someone!"),
    "chase": (orderly_chase, 4, "mid", "Санитар гонится", "An orderly gives chase"),
    "lost": (orderly_lost, 3, "mid", "Санитар потерял след", "An orderly lost the trail"),
    "search": (orderly_search, 4, "mid", "Санитар ищет рядом", "An orderly searches nearby"),
    "hiding_search": (orderly_hiding_search, 3, "mid", "Санитар принюхивается к укрытиям", "An orderly sniffs at the hiding places"),
    "found": (orderly_found, 2, "mid", "Санитар нашёл спрятавшегося", "An orderly found someone hiding"),
    "give_up": (orderly_give_up, 3, "soft", "Санитар бросил искать", "An orderly gives up the search"),
    "grab": (orderly_grab, 2, "loud", "Санитар хватает", "An orderly grabs"),
    "stunned": (orderly_stunned, 2, "mid", "Санитар оглушён", "An orderly is stunned"),
    "roll_call": (orderly_roll_call, 3, "mid", "Санитар стучит по трубе: перекличка", "An orderly knocks on a pipe: a roll call"),
    "roll_answer": (orderly_roll_answer, 3, "mid", "Стук в ответ", "A knock answers"),
})

SHELEST = sounds("shelest", {
    "idle": (shelest_idle, 4, "soft", "Доктор Шелест шелестит бумагами", "Doctor Shelest rustles his papers"),
    "alert": (shelest_alert, 3, "mid", "Доктор Шелест прислушивается", "Doctor Shelest listens"),
    "investigate": (shelest_investigate, 2, "mid", "Доктор Шелест идёт посмотреть", "Doctor Shelest goes to look"),
    "spotted": (shelest_spotted, 3, "loud", "Доктор Шелест увидел пациента!", "Doctor Shelest has seen a patient!"),
    "chase": (shelest_chase, 3, "mid", "Доктор Шелест идёт следом", "Doctor Shelest follows"),
    "lost": (shelest_lost, 2, "mid", "Доктор Шелест потерял пациента", "Doctor Shelest lost his patient"),
    "search": (shelest_search, 2, "mid", "Доктор Шелест ищет", "Doctor Shelest searches"),
    "hiding_search": (shelest_hiding_search, 2, "mid", "Доктор Шелест осматривает укрытия", "Doctor Shelest looks into the hiding places"),
    "found": (shelest_found, 2, "mid", "Доктор Шелест нашёл", "Doctor Shelest found one"),
    "give_up": (shelest_give_up, 2, "soft", "Доктор Шелест уходит", "Doctor Shelest walks away"),
    "breaker": (shelest_breaker, 2, "mid", "Доктор Шелест гасит свет", "Doctor Shelest puts the lights out"),
    "grab": (shelest_grab, 2, "loud", "Доктор Шелест хватает", "Doctor Shelest grabs"),
})

WHISPERER = sounds("whisperer", {
    "whisper": (whisperer_whisper, 5, "soft", "Кто-то дышит за спиной", "Something breathes behind you"),
    "steal": (whisperer_steal, 2, "mid", "Шептун что-то забрал", "The Whisperer took something"),
})

BRUTE = sounds("brute", {
    "alert": (brute_alert, 3, "mid", "Громила ворчит: услышал", "The Brute grunts: it heard something"),
    "spotted": (brute_roar, 2, "loud", "Громила ревёт: увидел!", "The Brute roars: it has seen someone!"),
    "chase": (brute_chase, 3, "mid", "Громила гонится", "The Brute gives chase"),
    "lost": (brute_lost, 2, "mid", "Громила сопит: потерял", "The Brute snorts: it lost the trail"),
    "grab": (brute_roar, 2, "loud", "Громила хватает", "The Brute grabs"),
    "stunned": (brute_stunned, 2, "mid", "Громила воет", "The Brute howls"),
})

LISTENER = sounds("listener", {
    "alert": (listener_clicks(5, 0.05, 1.15), 3, "mid", "Слухач щёлкает: услышал", "The Listener clicks: it heard something"),
    "listen": (listener_clicks(7, 0.12, 1.3), 2, "mid", "Слухач замер и слушает", "The Listener stands still and listens"),
    "spotted": (listener_spotted, 2, "loud", "Слухач трещит: нашёл!", "The Listener rattles: it found someone!"),
})

CRAWLER = sounds("crawler", {
    "alert": (crawler_alert, 3, "mid", "Ползун шипит", "The Crawler hisses"),
    "spotted": (crawler_spotted, 2, "loud", "Ползун визжит: увидел!", "The Crawler screeches: it has seen someone!"),
    "flee": (crawler_flee, 2, "mid", "Ползун шипит от света", "The Crawler hisses at the light"),
})


STOKER = sounds("stoker", {
    "idle": (stoker_idle, 3, "soft", "Кочегар тяжело дышит, кочерга скребёт пол", "The Stoker breathes hard, his poker scrapes the floor"),
    "alert": (stoker_alert, 3, "mid", "Кочегар что-то услышал", "The Stoker heard something"),
    "investigate": (stoker_investigate, 2, "mid", "Кочегар идёт на звук", "The Stoker goes towards the sound"),
    "spotted": (stoker_spotted, 2, "loud", "Кочегар ревёт: увидел!", "The Stoker roars: he has seen someone!"),
    "chase": (stoker_chase, 3, "mid", "Кочегар гонится", "The Stoker gives chase"),
    "lost": (stoker_lost, 2, "mid", "Кочегар потерял след", "The Stoker lost the trail"),
    "search": (stoker_search, 2, "mid", "Кочегар ищет рядом", "The Stoker searches nearby"),
    "hiding_search": (stoker_hiding_search, 2, "mid", "Кочегар стучит кочергой по укрытиям", "The Stoker raps his poker on the hiding places"),
    "found": (stoker_found, 2, "mid", "Кочегар нашёл спрятавшегося", "The Stoker found someone hiding"),
    "give_up": (stoker_give_up, 2, "soft", "Кочегар уходит к своим топкам", "The Stoker goes back to his fires"),
    "breaker": (stoker_breaker, 2, "mid", "Кочегар открывает вентиль — пар!", "The Stoker opens a valve — steam!"),
    "grab": (stoker_spotted, 2, "loud", "Кочегар хватает", "The Stoker grabs"),
    "stunned": (stoker_stunned, 2, "mid", "Кочегар воет", "The Stoker howls"),
})


LIBRARIAN = sounds("librarian", {
    "idle": (librarian_idle, 3, "soft", "Библиотекарша листает страницы на ходу", "The Librarian turns pages as she walks"),
    "hush": (librarian_hush, 4, "mid", "Тс-с-с… Библиотекарша рядом", "Shhh… The Librarian is near"),
    "alert": (librarian_alert, 2, "mid", "Библиотекарша замерла и слушает", "The Librarian stands still and listens"),
    "investigate": (librarian_investigate, 2, "mid", "Библиотекарша идёт на звук", "The Librarian goes towards the sound"),
    "spotted": (librarian_spotted, 2, "loud", "Библиотекарша кричит: нашла!", "The Librarian screams: she has found someone!"),
    "chase": (librarian_chase, 3, "mid", "Библиотекарша шипит — она бежит за вами", "The Librarian hisses — she runs after you"),
    "lost": (librarian_lost, 2, "mid", "Библиотекарша потеряла звук", "The Librarian lost the sound"),
    "search": (librarian_search, 2, "mid", "Библиотекарша ощупывает корешки", "The Librarian feels along the spines"),
    "hiding_search": (librarian_hiding_search, 2, "mid", "Библиотекарша стучит в дверцы", "The Librarian knocks on the doors"),
    "found": (librarian_found, 2, "mid", "Библиотекарша нашла спрятавшегося", "The Librarian found someone hiding"),
    "give_up": (librarian_give_up, 2, "soft", "Библиотекарша закрыла книгу и уходит", "The Librarian shuts her book and goes"),
    "scatter": (librarian_scatter, 2, "soft", "Библиотекарша кладёт книгу на пол", "The Librarian lays a book on the floor"),
    "grab": (librarian_spotted, 2, "loud", "Библиотекарша хватает", "The Librarian grabs"),
    "stunned": (librarian_stunned, 2, "mid", "Библиотекарша оглушена", "The Librarian is stunned"),
})


def all_lines() -> list[Line]:
    return SCRIPT + ORDERLY + SHELEST + WHISPERER + BRUTE + LISTENER + CRAWLER + STOKER + LIBRARIAN


def ids() -> set[str]:
    return {line.id for line in all_lines()}


def file_of(line: Line, variant: int) -> str:
    """The file of a variant of a wordless line under sounds/, without .ogg: voice/orderly/spotted_2."""
    speaker, _, rest = line.id.partition(".")
    return f"voice/{speaker}/{rest.replace('.', '_')}_{variant + 1}"


def files() -> dict[str, tuple[Line, int]]:
    """Every file of the wordless lines."""
    return {file_of(line, variant): (line, variant) for line in all_lines() if not line.words for variant in range(len(line.texts))}


def event_of(line: Line, variant: int) -> str:
    """The sound event the game plays for a variant: its own for a wordless line, its speaker's carrier for a line of text."""
    return SPEAKERS[line.speaker].carrier if line.words else f"voice.{line.id}.{variant + 1}"


def key_of(line: Line, variant: int) -> str:
    return f"voice.polnoch.{line.id}.{variant + 1}"


def text_ticks(line: Line, variant: int) -> int:
    """How long a line of text stays on the screen, game ticks."""
    return int(math.ceil(reading_seconds(*line.texts[variant]) * 20.0))


def problems() -> list[str]:
    found = []
    seen = set()
    for line in all_lines():
        if line.id in seen:
            found.append(f"line {line.id}: defined twice")
        seen.add(line.id)
        if line.speaker not in SPEAKERS:
            found.append(f"line {line.id}: no speaker «{line.speaker}»")
            continue
        if not line.texts:
            found.append(f"line {line.id}: has no variants")
        for ru, en in line.texts:
            if not ru.strip() or not en.strip():
                found.append(f"line {line.id}: an empty text")
        speaker = SPEAKERS[line.speaker]
        if line.words and not speaker.carrier:
            found.append(f"line {line.id}: a line of text of «{line.speaker}», who has no sound to mark it with")
        if not line.words and not speaker.positional:
            found.append(f"line {line.id}: a wordless sound of «{line.speaker}», who has no place to make it from")
        if not line.words and line.kind not in sl.LOUDNESS:
            found.append(f"line {line.id}: unknown kind of loudness «{line.kind}»")
    return found
