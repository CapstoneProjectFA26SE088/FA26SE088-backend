package com.fa26se088.filmlink.service.order.impl;

import com.fa26se088.filmlink.dto.masterdata.response.FilmFormatResponse;
import com.fa26se088.filmlink.dto.masterdata.response.FilmProcessResponse;
import com.fa26se088.filmlink.dto.masterdata.response.FilmStockResponse;
import com.fa26se088.filmlink.dto.order.response.FilmRollContextResponse;
import com.fa26se088.filmlink.entity.order.FilmRoll;
import com.fa26se088.filmlink.service.masterdata.MasterdataService;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * UC20, UC22 (N-05): nạp danh mục cho {@link FilmRollContextFactory} theo lô. Mỗi lần gọi tốn tối
 * đa 3 câu truy vấn (dòng phim, quy trình, khổ) dù đơn có bao nhiêu cuộn. Danh mục đọc mọi trạng
 * thái vì đơn cũ vẫn phải hiện đúng tên khi mục đã ngừng dùng.
 */
@Component
@RequiredArgsConstructor
class FilmRollContextLoader {

  private final MasterdataService masterdataService;

  /** {@code filmRollId → film} cho các cuộn đã lưu. */
  Map<Long, FilmRollContextResponse> loadByRollId(List<FilmRoll> rolls) {
    List<RollSettings> settings =
        rolls.stream()
            .map(
                roll ->
                    new RollSettings(
                        roll.getFilmStockId(),
                        roll.getFilmStockNameText(),
                        roll.getFilmFormatId(),
                        roll.getFilmProcessId(),
                        roll.getShootingIso(),
                        roll.getPushPullStops()))
            .toList();
    return byRollId(rolls, load(settings));
  }

  /** Ghép {@code films} (cùng thứ tự với {@code rolls}) theo id cuộn, không nạp lại danh mục. */
  static Map<Long, FilmRollContextResponse> byRollId(
      List<FilmRoll> rolls, List<FilmRollContextResponse> films) {
    Map<Long, FilmRollContextResponse> result = HashMap.newHashMap(rolls.size());
    for (int i = 0; i < rolls.size(); i++) {
      result.put(rolls.get(i).getId(), films.get(i));
    }
    return result;
  }

  /** Context của từng cuộn, cùng thứ tự với {@code rolls}. */
  List<FilmRollContextResponse> load(List<RollSettings> rolls) {
    Map<Long, FilmStockResponse> stocks =
        byId(
            masterdataService.getFilmStocksByIds(
                ids(rolls.stream().map(RollSettings::filmStockId))),
            FilmStockResponse::id);
    Map<Long, FilmProcessResponse> processes =
        byId(
            masterdataService.getFilmProcessesByIds(
                ids(
                    Stream.concat(
                        rolls.stream().map(RollSettings::filmProcessId),
                        stocks.values().stream().map(FilmStockResponse::defaultFilmProcessId)))),
            FilmProcessResponse::id);
    Map<Long, FilmFormatResponse> formats =
        byId(
            masterdataService.getFilmFormatsByIds(
                ids(rolls.stream().map(RollSettings::filmFormatId))),
            FilmFormatResponse::id);
    return rolls.stream()
        .map(
            roll -> {
              FilmStockResponse stock =
                  roll.filmStockId() == null ? null : stocks.get(roll.filmStockId());
              return FilmRollContextFactory.create(
                  stock,
                  stock == null ? null : processes.get(stock.defaultFilmProcessId()),
                  roll.filmStockNameText(),
                  formats.get(roll.filmFormatId()),
                  processes.get(roll.filmProcessId()),
                  roll.shootingIso(),
                  roll.pushPullStops());
            })
        .toList();
  }

  private static Set<Long> ids(Stream<Long> ids) {
    return ids.filter(Objects::nonNull).collect(Collectors.toSet());
  }

  private static <T> Map<Long, T> byId(List<T> items, Function<T, Long> id) {
    return items.stream().collect(Collectors.toMap(id, Function.identity()));
  }

  /** Thông số của một cuộn cần để dựng context: lấy từ request (báo giá) hoặc từ cuộn đã lưu. */
  record RollSettings(
      Long filmStockId,
      String filmStockNameText,
      Long filmFormatId,
      Long filmProcessId,
      Short shootingIso,
      short pushPullStops) {}
}
