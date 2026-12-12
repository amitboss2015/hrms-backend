package com.example.hrms.registration.repo;

import com.example.hrms.registration.domain.RegistrationOtp;
import com.example.hrms.registration.domain.RegistrationOtp.Channel;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

public interface RegistrationOtpRepository extends JpaRepository<RegistrationOtp, Long> {

    Optional<RegistrationOtp> findTopByChannelAndDestinationOrderByCreatedAtDesc(
            Channel channel, String destination);

    Optional<RegistrationOtp> findByVerifiedTokenAndVerifiedTrue(String verifiedToken);

    @Modifying
    @Transactional
    void deleteByChannelAndDestination(Channel channel, String destination);
}
