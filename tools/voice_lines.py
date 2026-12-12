"""The voices of the mod (stage 10): who speaks, what they say, and how the speech is made.

Speech is synthesized by espeak-ng (pip install -r tools/requirements-voice.txt: the package espeakng-loader carries the
library and its Russian voice) and then put where it belongs: the announcer of «Полночный эфир» comes through studio
equipment, the public address through a horn loudspeaker in a tiled corridor, the orderlies through a throat that is not
quite a person's, «Шептун» in a whisper. The voices speak Russian, the language of the Institute; the subtitles are in
the player's language (`ru` and `en` of every line).

A line has an id (`orderly.spotted`), a speaker and one or more variants. Each variant is a file
(`sounds/voice/orderly/spotted_2.ogg`), a sound event (`polnoch:voice.orderly.spotted.2`) and a text
(`voice.polnoch.orderly.spotted.2`). Lines of a trial's script are played by the action `say`; the lines of the enemies
are their cues (`<voice>.<cue>`), played by the round when an enemy changes what it does. Wordless sounds of an enemy
(a growl, clicks, a hiss) are lines too — made by tools/sound_designs.py, without subtitles of speech.

tools/gen_sounds.py --voice renders the lines; the manifest remembers what each file was made from (`fingerprint`), so
--check notices a text that changed without its sound.
"""

from __future__ import annotations

import ctypes
import fnmatch
import hashlib
from dataclasses import dataclass
from pathlib import Path
from typing import Callable

import numpy as np

import soundlib as sl
from soundlib import samples

RATE = 22050  # the files of speech: nothing of a loudspeaker's voice lives above 8 kHz
QUALITY = 0.3  # of the Vorbis encoder: speech through a loudspeaker does not need more
# Raise this when the way speech is made changes: every voice file is then stale until it is rendered again.
ENGINE = "espeak-ng · voice chain 1"


@dataclass(frozen=True)
class Speaker:
    """
    Who speaks.

    ru, en      the name in subtitles
    reach       how far the voice carries, blocks; 0 — it is not in the world (the announcer speaks in everyone's ear)
    positional  the voice comes from the enemy that speaks
    voice       the espeak-ng voice
    speed       words a minute
    pitch       0–99
    chain       what the speech goes through (CHAINS)
    """

    ru: str
    en: str
    reach: float
    positional: bool
    voice: str = "ru"
    speed: int = 150
    pitch: int = 40
    chain: str = "studio"


@dataclass(frozen=True)
class Line:
    """
    A voice line.

    id      `<speaker or voice set>.<what>`
    speaker who says it
    texts   its variants: (ru, en) — what the subtitles show
    say     what the synthesizer reads instead of `ru`, by variant, where the written text is not how it is said
            («ПКМ», «№ 1», «лестница Б»)
    make    for a wordless line: draws variant n (rng, variant) instead of speech
    speech  whether it has words (and so subtitles of speech)
    kind    how loud its files are made (soundlib.LOUDNESS): speech is «voice», a roar is «loud»
    """

    id: str
    speaker: str
    texts: tuple[tuple[str, str], ...]
    say: tuple[str | None, ...] = ()
    make: Callable | None = None
    speech: bool = True
    kind: str = "voice"


SPEAKERS: dict[str, Speaker] = {
    "announcer": Speaker("Диктор", "Announcer", 0.0, False, "ru", 158, 46, "studio"),
    "pa": Speaker("Громкая связь", "Public address", 0.0, False, "ru+f2", 140, 55, "horn"),
    "polygon": Speaker("Динамик", "Speaker", 0.0, False, "ru+m2", 150, 38, "box"),
    "shelest": Speaker("Доктор Шелест", "Doctor Shelest", 32.0, True, "ru+m7", 122, 22, "doctor"),
    "orderly": Speaker("Санитар", "Orderly", 24.0, True, "ru+m3", 160, 34, "orderly"),
    "whisperer": Speaker("Шептун", "Whisperer", 12.0, True, "ru+whisper", 120, 40, "whisper"),
    "brute": Speaker("Громила", "Brute", 28.0, True),
    "listener": Speaker("Слухач", "Listener", 24.0, True),
    "crawler": Speaker("Ползун", "Crawler", 20.0, True),
}

# How the written word is said where the synthesizer would spell it out.
SPOKEN = (
    ("ПКМ", "правую кнопку мыши"),
    ("№ 1", "номер один"),
    ("№ 2", "номер два"),
    ("лестница Б", "лестница бэ"),
    ("лестницу Б", "лестницу бэ"),
    ("лестницы Б", "лестницы бэ"),
    ("лестница А", "лестница а"),
    ("электрощитовая", "электро щитовая"),
    ("„", ""),
    ("“", ""),
    ("…", "."),
)


def spoken(text: str) -> str:
    for written, said in SPOKEN:
        text = text.replace(written, said)
    return text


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
    ("announcer.white_hospital.keycard", "Ключ-карта у вас. Лестница Б — в восточном конце стационара. Архив и оперблок — на втором этаже",
     "You have the key card. Stairwell B is at the east end of the wards. The archive and the operating block are upstairs"),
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
     "Образцы у вас. Проход во флигель открыт — из комнаты охраны в северном конце восточного коридора, второй этаж. "
     "Дальше — лестница флигеля наверх, лаборатория, анализатор — на её западной стороне",
     "You have the samples. The passage into the wing is open — through the security room at the north end of the east corridor, upper floor. "
     "Then up the stairs of the wing to the laboratory; the analyzer is on its west side"),
    ("announcer.white_hospital.hint_lab",
     "В лабораторию: комната охраны в северном конце восточного коридора второго этажа, переход, коридор флигеля, лестница наверх. "
     "Анализатор — на западной стороне лаборатории",
     "To the laboratory: the security room at the north end of the east corridor of the upper floor, the passage, the wing corridor, the stairs up. "
     "The analyzer is on the west side of the laboratory"),
    ("announcer.white_hospital.lift",
     "Анализ пошёл. Выписка: лифт — в коридоре лаборатории, напротив её дверей. Лебёдку крутят вдвоём, и в кабине должны быть все",
     "The analysis is running. Discharge: the lift in the laboratory corridor, opposite its doors. Two turn the winch, and everybody must be in the cabin"),
    ("announcer.white_hospital.hint_lift", "Лебёдка — в кабине лифта. Держите ПКМ вдвоём: одному вдвое дольше",
     "The winch is in the lift cabin. Hold RMB, two of you: alone it takes twice as long"),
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
     "The breakers: ground floor — the switchboard by the gate, upper floor — the closet by stairwell B, third floor — the laboratory switch room"),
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
    # «Диктор» on the air (the threat director, stage 7).
    ("announcer.on_air.lull", "Скучно. Зрители переключают канал — добавим огоньку",
     "Boring. The viewers are switching channels — let's liven things up"),
    ("announcer.on_air.peak", "Вот это эфир! Рейтинг ползёт вверх",
     "Now that's a show! The rating is climbing"),
))


# --- What the enemies say --------------------------------------------------------------------------------------

def cues(voice: str, table: dict[str, tuple[tuple[str, str], ...]]) -> list[Line]:
    return [Line(f"{voice}.{cue}", voice, texts) for cue, texts in table.items()]


# The cues of an enemy's voice: what the round plays when the enemy changes what it does (RoundSound, EnemyCue).
ORDERLY = cues("orderly", {
    "idle": (("Тихий час… тихий час…", "Quiet hour… quiet hour…"), ("Все по палатам. Все по палатам.", "Everyone to the wards. Everyone to the wards."),
             ("Режим есть режим.", "Rules are rules."), ("Никого. Пока никого.", "No one. No one yet."),
             ("Свет не жечь. Не шуметь.", "No lights. No noise."), ("Кто не спит — тот нарушает.", "Whoever is awake is out of line.")),
    "alert": (("Кто здесь?", "Who's there?"), ("Что это было?", "What was that?"), ("Слышу.", "I hear you."), ("Шаги?..", "Footsteps?..")),
    "investigate": (("Проверю.", "I'll check."), ("Сейчас посмотрим.", "Let's have a look."), ("Иду, иду.", "Coming, coming.")),
    "spotted": (("Нашёл!", "Found one!"), ("Вот он!", "There!"), ("Стоять!", "Stop right there!"), ("Нарушитель!", "Out of bed!")),
    "chase": (("Не уйдёшь!", "You won't get away!"), ("Стой, кому говорю!", "Stop, I said!"), ("Назад в палату!", "Back to your ward!"),
              ("Держи его!", "Get him!")),
    "lost": (("Где он?..", "Where did he go?.."), ("Ушёл…", "Gone…"), ("Только что был здесь.", "He was right here.")),
    "search": (("Вылезай. Хуже будет.", "Come out. It only gets worse."), ("Я знаю, ты рядом.", "I know you are close."),
               ("Тихо как… слишком тихо.", "So quiet… too quiet."), ("Далеко не ушёл.", "He can't be far.")),
    "hiding_search": (("А если тут?", "And in here?"), ("Шкафчики… проверим шкафчики.", "The lockers… let's check the lockers."),
                      ("Под койкой смотрел?", "Looked under the cot yet?")),
    "found": (("Вот ты где.", "There you are."), ("Попался.", "Got you.")),
    "give_up": (("Показалось.", "Must have been nothing."), ("Никого. Возвращаюсь на пост.", "No one. Going back to my post."), ("Отбой.", "Stand down.")),
    "grab": (("Попался!", "Got you!"), ("Держу!", "I've got him!")),
    "stunned": (("А-а!..", "Argh!.."), ("Ох…", "Ugh…")),
    "roll_call": (("Первый пост, ответьте.", "Post one, respond."), ("Второй пост, как у вас?", "Post two, how is it there?"),
                  ("Посты, перекличка.", "All posts, roll call.")),
    "roll_answer": (("Пост на месте. Тихо.", "Post in place. Quiet."), ("Чисто.", "Clear."), ("Без происшествий.", "Nothing to report.")),
})

SHELEST = cues("shelest", {
    "idle": (("Тише… тише…", "Hush… hush…"), ("Режим — лучшее лекарство.", "Routine is the best medicine."), ("Все должны спать.", "Everyone must sleep."),
             ("Ночью не ходят.", "Nobody walks at night.")),
    "alert": (("Кто не спит?", "Who is not asleep?"), ("Я слышу шаги.", "I hear footsteps."), ("Пациент?..", "A patient?..")),
    "investigate": (("Посмотрим…", "Let us see…"), ("Сейчас проверим.", "We will check that.")),
    "spotted": (("Пациент не в постели.", "A patient out of bed."), ("Вот вы где.", "There you are."), ("Вернитесь в палату.", "Go back to your ward.")),
    "chase": (("Не бегайте. Вам вредно.", "Do not run. It is bad for you."), ("Процедуры ещё не окончены.", "The treatment is not over."),
              ("Куда же вы?", "Where are you going?")),
    "lost": (("Спрятались. Напрасно.", "Hiding. No use."), ("Я подожду.", "I can wait.")),
    "search": (("Я только посмотрю.", "I will only have a look."), ("Свет всё покажет.", "The light will show everything."),
               ("Откройте. Это обход.", "Open up. This is the round.")),
    "hiding_search": (("Здесь?..", "In here?.."), ("Не дышите — так даже лучше.", "Hold your breath — all the better.")),
    "found": (("Нашёлся.", "Found."), ("На процедуру.", "Time for your treatment.")),
    "give_up": (("Покой. Тишина.", "Rest. Silence."), ("Спите.", "Sleep.")),
    "breaker": (("Слишком ярко.", "Too bright."), ("Гасим свет.", "Lights out.")),
    "grab": (("Спокойно. Это быстро.", "Easy now. It is quick."), ("Не дёргайтесь.", "Hold still.")),
})

WHISPERER = cues("whisperer", {
    "whisper": (("Отдай…", "Give it here…"), ("Тише… тише…", "Hush… hush…"), ("Не оглядывайся…", "Don't look back…"), ("Ты один…", "You are alone…"),
                ("Темнота… хорошо…", "Darkness… good…")),
    "steal": (("Моё…", "Mine…"), ("Спасибо…", "Thank you…")),
})


def wordless() -> list[Line]:
    """Sounds of a throat instead of words: «Громила», «Слухач», «Ползун»."""
    import sound_designs as sd

    def growls(low: float, high: float, seconds: tuple[float, float], rough: float = 1.0):
        return lambda rng, variant: sd.room(sd.growl(rng, rng.uniform(*seconds), rng.uniform(low, high), rough), rng, 0.4, 0.18)

    def roar(rng, variant):
        return sl.reverb(sl.mix(sd.growl(rng, rng.uniform(1.1, 1.4), rng.uniform(52, 62), 0.8), 0.6 * sd.growl(rng, 1.0, rng.uniform(96, 110), 1.3)),
                         1.2, 0.3, rng, bright=0.4, size=1.2)

    def clicks(count: int, gap: float, stretch: float):
        def make(rng, variant):
            parts, at, step = [], 0.0, gap
            for _ in range(count):
                parts.append((sl.mix(sl.click(rng, rng.uniform(2300, 2800), 0.01, 0.3), 0.6 * sd.wood_knock(rng, 700, 0.02, 1.0, 0.0)), at))
                at += step
                step *= stretch
            return sl.reverb(sl.mix(*parts), 1.0, 0.3, rng, bright=0.7)
        return make

    def screech(rng, variant):
        n = samples(rng.uniform(0.5, 0.7))
        pitch = sl.glide(n, rng.uniform(900, 1100), rng.uniform(1700, 2100), 0.5) * (1.0 + 0.05 * sl.sine(rng.uniform(28, 36), n))
        voice = sl.body(sl.saw(pitch, n, 14), [(1500.0, 5.0, 1.0), (3200.0, 6.0, 0.8)], dry=0.2)
        air = 0.4 * sl.band_noise(n, rng, 5200.0, 3000.0)
        return sd.room(sl.saturate(voice + air, 3.0) * sl.env_points(n, [(0, 0), (0.04, 1), (len(pitch) / sl.SR * 0.7, 0.8), (len(pitch) / sl.SR, 0)]), rng, 0.4, 0.18)

    ru_en = {
        "brute": {"alert": ("Громила ворчит", "The Brute grunts"), "spotted": ("Громила ревёт", "The Brute roars"),
                  "chase": ("Громила рычит", "The Brute growls"), "lost": ("Громила сопит", "The Brute snorts"),
                  "grab": ("Громила ревёт", "The Brute roars"), "stunned": ("Громила воет", "The Brute howls")},
        "listener": {"alert": ("Слухач щёлкает", "The Listener clicks"), "listen": ("Слухач прислушивается", "The Listener listens"),
                     "spotted": ("Слухач трещит", "The Listener rattles")},
        "crawler": {"alert": ("Ползун шипит", "The Crawler hisses"), "spotted": ("Ползун визжит", "The Crawler screeches"),
                    "flee": ("Ползун шипит от света", "The Crawler hisses at the light")},
    }
    makers = {
        "brute.alert": (growls(70, 84, (0.4, 0.6)), 3, "mid"), "brute.spotted": (roar, 2, "loud"), "brute.chase": (growls(58, 72, (0.8, 1.1)), 3, "mid"),
        "brute.lost": (growls(84, 100, (0.35, 0.5), 1.6), 2, "mid"), "brute.grab": (roar, 2, "loud"),
        "brute.stunned": (growls(120, 150, (0.7, 0.9), 2.0), 2, "mid"),
        "listener.alert": (clicks(5, 0.05, 1.15), 3, "mid"), "listener.listen": (clicks(7, 0.12, 1.3), 2, "mid"),
        "listener.spotted": (clicks(14, 0.022, 1.0), 2, "loud"),
        "crawler.alert": (lambda rng, v: sd.enemy_hiss(rng, v), 3, "mid"), "crawler.spotted": (screech, 2, "loud"),
        "crawler.flee": (lambda rng, v: sl.mix(sd.enemy_hiss(rng, v), 0.5 * screech(rng, v)), 2, "mid"),
    }
    lines = []
    for line_id, (maker, variants, kind) in makers.items():
        voice, cue = line_id.split(".")
        lines.append(Line(line_id, voice, tuple(ru_en[voice][cue] for _ in range(variants)), make=maker, speech=False, kind=kind))
    return lines


def all_lines() -> list[Line]:
    return SCRIPT + ORDERLY + SHELEST + WHISPERER + wordless()


def ids() -> set[str]:
    return {line.id for line in all_lines()}


def file_of(line: Line, variant: int) -> str:
    """The file of a variant under sounds/, without .ogg: voice/orderly/spotted_2."""
    speaker, _, rest = line.id.partition(".")
    return f"voice/{speaker}/{rest.replace('.', '_')}_{variant + 1}"


def event_of(line: Line, variant: int) -> str:
    return f"voice.{line.id}.{variant + 1}"


def key_of(line: Line, variant: int) -> str:
    return f"voice.polnoch.{line.id}.{variant + 1}"


def said(line: Line, variant: int) -> str:
    if variant < len(line.say) and line.say[variant]:
        return line.say[variant]
    return spoken(line.texts[variant][0])


def fingerprint(line: Line, variant: int) -> str:
    """What a voice file was made from: the engine, the speaker's settings and the words."""
    speaker = SPEAKERS[line.speaker]
    source = f"wordless|{line.kind}" if line.make else f"{speaker.voice}|{speaker.speed}|{speaker.pitch}|{speaker.chain}|{said(line, variant)}"
    return hashlib.sha256(f"{ENGINE}|{line.id}|{variant}|{source}".encode("utf-8")).hexdigest()[:16]


def problems() -> list[str]:
    found = []
    seen = set()
    for line in all_lines():
        if line.id in seen:
            found.append(f"voice line {line.id}: defined twice")
        seen.add(line.id)
        if line.speaker not in SPEAKERS:
            found.append(f"voice line {line.id}: no speaker «{line.speaker}»")
        if not line.texts:
            found.append(f"voice line {line.id}: has no variants")
        for ru, en in line.texts:
            if not ru.strip() or not en.strip():
                found.append(f"voice line {line.id}: an empty text")
    return found


# --- The synthesizer -------------------------------------------------------------------------------------------

class Espeak:
    """espeak-ng through its C library: text in, samples out."""

    def __init__(self) -> None:
        import espeakng_loader

        self.lib = ctypes.CDLL(espeakng_loader.get_library_path())
        self.rate = self.lib.espeak_Initialize(1, 0, espeakng_loader.get_data_path().encode(), 0)  # 1: the samples come back to us
        if self.rate <= 0:
            raise RuntimeError("espeak-ng did not start")
        self.chunks: list[np.ndarray] = []
        callback = ctypes.CFUNCTYPE(ctypes.c_int, ctypes.POINTER(ctypes.c_short), ctypes.c_int, ctypes.c_void_p)

        def collect(wave, count, _events):
            if wave and count > 0:
                self.chunks.append(np.ctypeslib.as_array(wave, shape=(count,)).copy())
            return 0

        self.callback = callback(collect)
        self.lib.espeak_SetSynthCallback(self.callback)

    def speak(self, text: str, voice: str, speed: int, pitch: int) -> np.ndarray:
        if self.lib.espeak_SetVoiceByName(voice.encode()) != 0:
            raise RuntimeError(f"espeak-ng has no voice «{voice}»")
        self.lib.espeak_SetParameter(1, speed, 0)   # rate, words a minute
        self.lib.espeak_SetParameter(3, pitch, 0)   # pitch
        self.lib.espeak_SetParameter(4, 55, 0)      # how far the pitch moves
        self.chunks = []
        data = text.encode("utf-8")
        if self.lib.espeak_Synth(data, len(data) + 1, 0, 0, 0, 1, None, None) != 0:
            raise RuntimeError(f"espeak-ng could not say «{text}»")
        self.lib.espeak_Synchronize()
        if not self.chunks:
            raise RuntimeError(f"espeak-ng said nothing for «{text}»")
        wave = np.concatenate(self.chunks).astype(np.float64) / 32768.0
        return sl.resample(wave, self.rate, sl.SR)


def squeeze(x: np.ndarray, amount: float = 0.6) -> np.ndarray:
    """A compressor of the simplest kind: loud stretches are pulled down towards the quiet ones (speech stays even)."""
    level = sl.lowpass(np.abs(x), 12.0) + 1e-4
    level = np.maximum(level, 0.0) + 1e-4
    gain = (level / level.max()) ** (-amount)
    out = x * np.minimum(gain, 12.0)
    return out / (np.max(np.abs(out)) + 1e-12)


def deepen(x: np.ndarray, semitones: float) -> np.ndarray:
    """Lower (or higher) and, like a tape, slower (or faster)."""
    from scipy import signal

    ratio = 2.0 ** (-semitones / 12.0)
    return signal.resample(x, int(len(x) * ratio))


def chain_studio(x, rng):
    """The announcer: a studio microphone, a broadcast limiter, a television set in the corner of the room."""
    x = squeeze(sl.bandpass(x, 150.0, 6500.0, 2), 0.5)
    x = sl.saturate(x + 0.25 * sl.resonate(x, 2800.0, 2.0), 1.6)
    return sl.reverb(x, 0.5, 0.12, rng, bright=0.6, size=0.5)


def chain_horn(x, rng):
    """The public address: a horn loudspeaker somewhere down a tiled corridor, its echo coming back late."""
    x = sl.speaker(squeeze(x, 0.7), rng, 380.0, 3000.0, 3.0, hiss=0.008, hum=0.004, peak=1500.0)
    echo = np.concatenate([np.zeros(samples(0.13)), 0.35 * sl.lowpass(x, 1800.0)])
    return sl.reverb(sl.mix(x, echo), 2.4, 0.55, rng, bright=0.4, predelay=0.04, size=2.2)


def chain_box(x, rng):
    """A small loudspeaker box on a wall of the proving ground."""
    x = sl.speaker(squeeze(x, 0.6), rng, 450.0, 2800.0, 2.5, hiss=0.01, hum=0.006, peak=1300.0)
    return sl.reverb(x, 0.9, 0.3, rng, bright=0.5, size=0.9)


def chain_doctor(x, rng):
    """Доктор Шелест: slow, low, too calm; a second voice a hair under the first."""
    low = deepen(x, 2.0)
    double = np.concatenate([np.zeros(samples(0.017)), deepen(x, 2.3)])
    voice = sl.mix(low, 0.5 * double[:len(low)])
    voice = squeeze(sl.bandpass(voice, 90.0, 5200.0, 2), 0.5)
    voice = voice + 0.2 * sl.resonate(voice, 220.0, 3.0)
    return sl.reverb(sl.saturate(voice, 1.3), 1.1, 0.25, rng, bright=0.4, size=1.1)


def chain_orderly(x, rng):
    """An orderly: a flat voice with a rattle in the throat, as if it had been taught the words."""
    low = deepen(x, 3.0)
    n = len(low)
    rattle = 0.72 + 0.28 * sl.sine(rng.uniform(34.0, 41.0), n) * sl.smooth_random(n, rng, 6.0)
    voice = squeeze(sl.bandpass(low * rattle, 160.0, 3800.0, 2), 0.6)
    voice = sl.saturate(voice + 0.3 * sl.resonate(voice, 1150.0, 4.0), 2.2)
    return sl.reverb(voice, 0.7, 0.2, rng, bright=0.5, size=0.7)


def chain_whisper(x, rng):
    """«Шептун»: breath shaped into words, right behind the ear."""
    from scipy import signal

    n = len(x)
    envelope = sl.lowpass(np.abs(sl.highpass(x, 500.0)), 30.0)
    envelope = np.maximum(envelope, 0.0)
    envelope = envelope / (envelope.max() + 1e-12)
    air = sl.band_noise(n, rng, 2600.0 + 1200.0 * sl.smooth_random(n, rng, 3.0, -1, 1), 2600.0) * envelope
    voice = sl.highpass(x, 700.0) * 0.8 + 0.8 * air
    late = np.concatenate([np.zeros(samples(0.09)), 0.3 * voice])
    return sl.reverb(sl.mix(voice, late), 1.0, 0.3, rng, bright=0.7, size=1.0)


CHAINS = {"studio": chain_studio, "horn": chain_horn, "box": chain_box, "doctor": chain_doctor, "orderly": chain_orderly,
          "whisper": chain_whisper}


def render(line: Line, variant: int, engine: Espeak | None) -> np.ndarray:
    """One voice file at RATE: spoken and put through its chain, or drawn (a wordless line)."""
    rng = sl.rng_of(line.id, variant)
    if line.make:
        x = np.asarray(line.make(rng, variant), dtype=float)
    else:
        speaker = SPEAKERS[line.speaker]
        dry = engine.speak(said(line, variant), speaker.voice, speaker.speed, speaker.pitch)
        heard = np.nonzero(np.abs(dry) > 0.004)[0]
        dry = dry[max(0, heard[0] - samples(0.01)):heard[-1] + samples(0.03)] if len(heard) else dry
        x = CHAINS[speaker.chain](dry, rng)
    level = np.abs(x)
    heard = np.nonzero(level > level.max() * 0.002)[0]
    x = sl.fade(x[:heard[-1] + samples(0.03)], 0.004, 0.05)
    return sl.resample(sl.normalize(x, line.kind), sl.SR, RATE)


def generate(sound_dir: Path, manifest: dict, encode: Callable, only: str | None = None) -> int:
    """Renders the voice lines whose files are missing or made from something else; returns how many it wrote."""
    engine = None
    count = 0
    manifest.setdefault("voice", {})
    for line in all_lines():
        if only and not fnmatch.fnmatch(f"voice.{line.id}", only) and not fnmatch.fnmatch(line.id, only):
            continue
        for variant in range(len(line.texts)):
            file = file_of(line, variant)
            mark = fingerprint(line, variant)
            path = sound_dir / f"{file}.ogg"
            if path.exists() and manifest["voice"].get(file) == mark and file in manifest["files"] and not only:
                continue
            if engine is None and not line.make:
                engine = Espeak()
            x = render(line, variant, engine)
            manifest["files"][file] = encode(path, x, line.kind, RATE, QUALITY) | {"kind": line.kind}
            manifest["voice"][file] = mark
            count += 1
    return count
