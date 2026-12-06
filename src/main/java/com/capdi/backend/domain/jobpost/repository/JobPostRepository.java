package com.capdi.backend.domain.jobpost.repository;

import com.capdi.backend.domain.jobpost.entity.JobPost;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface JobPostRepository extends JpaRepository<JobPost, Long> {
    interface ExportContent {
        String getAnnouncementCode();
        String getTitle();
        String getDescription();
    }

    @Query("""
            select jp.announcement.announcementCode as announcementCode, jp.title as title, jp.description as description
            from JobPost jp
            where jp.announcement.announcementCode in :codes
              and jp.id = (select max(other.id) from JobPost other where other.announcement = jp.announcement)
            """)
    List<ExportContent> findLatestExportContent(@Param("codes") List<String> codes);
}
