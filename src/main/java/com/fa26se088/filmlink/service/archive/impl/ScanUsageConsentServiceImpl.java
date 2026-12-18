package com.fa26se088.filmlink.service.archive.impl;

import com.fa26se088.filmlink.client.storage.StorageClient;
import com.fa26se088.filmlink.dto.archive.response.LabSampleResponse;
import com.fa26se088.filmlink.dto.archive.response.SampleConsentFrameResponse;
import com.fa26se088.filmlink.dto.audit.request.AuditEntry;
import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.entity.archive.ScanFile;
import com.fa26se088.filmlink.entity.archive.ScanUsageConsent;
import com.fa26se088.filmlink.entity.audit.enums.AuditAction;
import com.fa26se088.filmlink.entity.audit.enums.AuditTargetType;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.mapper.archive.ArchiveMapper;
import com.fa26se088.filmlink.repository.archive.ScanFileRepository;
import com.fa26se088.filmlink.repository.archive.ScanUsageConsentRepository;
import com.fa26se088.filmlink.service.archive.ScanUsageConsentService;
import com.fa26se088.filmlink.service.audit.AuditLogService;
import com.fa26se088.filmlink.service.lab.FilmLabService;
import com.fa26se088.filmlink.utils.PageableUtils;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class ScanUsageConsentServiceImpl implements ScanUsageConsentService {

  private final ScanUsageConsentRepository scanUsageConsentRepository;
  private final ScanFileRepository scanFileRepository;
  private final LabSampleReader labSampleReader;
  private final FilmLabService filmLabService;
  private final AuditLogService auditLogService;
  private final StorageClient storageClient;
  private final ArchiveMapper archiveMapper;
  private final Clock clock;

  @Override
  @Transactional
  public Map<Long, Long> lockCurrentFrames(Collection<Long> scanFileIds) {
    return scanFileRepository.findCurrentByIdsForUpdate(scanFileIds).stream()
        .collect(Collectors.toMap(ScanFile::getId, ScanFile::getFilmRollId));
  }

  @Override
  @Transactional(readOnly = true)
  public Set<Long> getConsentedFrameIds(Collection<Long> scanFileIds) {
    return activeConsents(scanFileIds).keySet();
  }

  @Override
  @Transactional(readOnly = true)
  public List<SampleConsentFrameResponse> getRollFrames(Long filmRollId) {
    return toFrames(scanFileRepository.findCurrentByFilmRollId(filmRollId));
  }

  @Override
  @Transactional(readOnly = true)
  public List<SampleConsentFrameResponse> getFrames(Collection<Long> scanFileIds) {
    return toFrames(
        scanFileRepository.findByIdInOrderByFilmRollIdAscFrameNumberAscIdAsc(scanFileIds));
  }

  /** UC74, BR-66, BR-32: mỗi lần cấp là một dòng mới và một audit; đang có hiệu lực thì bỏ qua. */
  @Override
  @Transactional
  public int grant(Long filmLabId, Long grantedByAccountId, Collection<Long> scanFileIds) {
    Set<Long> missing = new LinkedHashSet<>(scanFileIds);
    missing.removeAll(activeConsents(scanFileIds).keySet());
    Instant now = clock.instant();
    for (Long scanFileId : missing) {
      ScanUsageConsent consent = new ScanUsageConsent();
      consent.setScanFileId(scanFileId);
      consent.setFilmLabId(filmLabId);
      consent.setGrantedByAccountId(grantedByAccountId);
      consent.setGrantedAt(now);
      scanUsageConsentRepository.save(consent);
      audit(AuditAction.SCAN_CONSENT_GRANTED, consent);
    }
    return missing.size();
  }

  /** UC74, BR-66, BR-32: ghi {@code revoked_at} và audit; chưa có consent thì bỏ qua. */
  @Override
  @Transactional
  public void revoke(Collection<Long> scanFileIds) {
    Instant now = clock.instant();
    for (ScanUsageConsent consent : activeConsents(scanFileIds).values()) {
      // ck_scan_usage_consents_revoked: revoked_at > granted_at, kể cả khi đồng hồ server bị lùi.
      Instant earliest = consent.getGrantedAt().plus(1, ChronoUnit.MILLIS);
      consent.setRevokedAt(now.isBefore(earliest) ? earliest : now);
      scanUsageConsentRepository.save(consent);
      audit(AuditAction.SCAN_CONSENT_REVOKED, consent);
    }
  }

  /** UC74, BR-66, BR-69, BR-36: chỉ trả link ảnh xem trước có watermark, không có link file gốc. */
  @Override
  @Transactional(readOnly = true)
  public PageResponse<LabSampleResponse> getLabSamples(Long filmLabId, Pageable pageable) {
    Pageable page = PageableUtils.unsorted(pageable);
    if (filmLabService.getLabBriefs(List.of(filmLabId)).isEmpty()) {
      throw new BusinessException(ErrorCode.LAB_NOT_FOUND, "Không tìm thấy Film Lab.");
    }
    return PageResponse.from(
        labSampleReader.find(filmLabId, clock.instant(), page),
        sample ->
            new LabSampleResponse(
                storageClient.signedUrl(sample.blobKey()),
                sample.frameNumber(),
                sample.grantedAt(),
                sample.authorName()));
  }

  /** Khung chỉ thuộc một đơn, một lab nên mỗi khung có tối đa một consent hiệu lực. */
  private Map<Long, ScanUsageConsent> activeConsents(Collection<Long> scanFileIds) {
    if (scanFileIds.isEmpty()) {
      return Map.of();
    }
    return scanUsageConsentRepository.findByScanFileIdInAndRevokedAtIsNull(scanFileIds).stream()
        .collect(Collectors.toMap(ScanUsageConsent::getScanFileId, Function.identity()));
  }

  private List<SampleConsentFrameResponse> toFrames(List<ScanFile> scans) {
    Map<Long, ScanUsageConsent> consents =
        activeConsents(scans.stream().map(ScanFile::getId).toList());
    return scans.stream()
        .map(
            scan ->
                archiveMapper.toSampleConsentFrame(
                    scan, storageClient.signedUrl(scan.getBlobKey()), consents.get(scan.getId())))
        .toList();
  }

  private void audit(AuditAction action, ScanUsageConsent consent) {
    auditLogService.recordSuccess(
        new AuditEntry(
            action,
            AuditTargetType.SCAN_FILE,
            consent.getScanFileId(),
            null,
            null,
            Map.of("consentId", consent.getId(), "filmLabId", consent.getFilmLabId())));
  }
}
