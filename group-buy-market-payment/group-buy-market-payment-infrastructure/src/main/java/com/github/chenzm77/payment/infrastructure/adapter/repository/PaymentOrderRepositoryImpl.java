package com.github.chenzm77.payment.infrastructure.adapter.repository;

import com.github.chenzm77.payment.domain.payment.model.aggregate.PaymentOrder;
import com.github.chenzm77.payment.domain.payment.repository.PaymentOrderRepository;
import com.github.chenzm77.payment.infrastructure.dao.mapper.PaymentOrderMapper;
import com.github.chenzm77.payment.infrastructure.dao.po.PaymentOrderPO;
import com.github.chenzm77.payment.infrastructure.util.segment.SegmentIdGenerator;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.BeanUtils;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class PaymentOrderRepositoryImpl implements PaymentOrderRepository {

    private final PaymentOrderMapper mapper;
    private final SegmentIdGenerator idGenerator;

    @Override
    public PaymentOrder findByOrderId(Long orderId) {
        return toEntity(mapper.selectByOrderId(orderId));
    }

    @Override
    public PaymentOrder findByPaymentNo(String paymentNo) {
        return toEntity(mapper.selectByPaymentNo(paymentNo));
    }

    @Override
    public PaymentOrder lockByOrderId(Long orderId) {
        return toEntity(mapper.lockByOrderId(orderId));
    }

    @Override
    public PaymentOrder saveOrGet(PaymentOrder payment) {
        payment.setId(idGenerator.nextId());
        try {
            mapper.insert(toPO(payment));
            return payment;
        } catch (DuplicateKeyException duplicate) {
            // INSERT 自成一次提交。冲突后重新读已提交数据，不沿用创建前的查询快照。
            PaymentOrder existing = findByOrderId(payment.getOrderId());
            if (existing == null) throw duplicate;
            return existing;
        }
    }

    @Override
    public boolean updateState(PaymentOrder payment, String previousStatus) {
        return mapper.updateState(toPO(payment), previousStatus) == 1;
    }

    @Override
    public List<Long> findDuePayments(long now, int limit) {
        return mapper.findDuePayments(now, limit);
    }

    @Override
    public List<Long> findDueRefunds(long now, int limit) {
        return mapper.findDueRefunds(now, limit);
    }

    @Override
    public boolean claimPaymentQuery(Long orderId, long now, long nextQueryAt) {
        return mapper.claimPaymentQuery(orderId, now, nextQueryAt) == 1;
    }

    @Override
    public boolean claimRefundAttempt(Long orderId, long now, long nextRetryAt) {
        return mapper.claimRefundAttempt(orderId, now, nextRetryAt) == 1;
    }

    private PaymentOrder toEntity(PaymentOrderPO source) {
        if (source == null) return null;
        PaymentOrder result = new PaymentOrder();
        BeanUtils.copyProperties(source, result);
        return result;
    }

    private PaymentOrderPO toPO(PaymentOrder source) {
        PaymentOrderPO result = new PaymentOrderPO();
        BeanUtils.copyProperties(source, result);
        return result;
    }

    @Override
    public List<PaymentOrder> findRefundReviews(long afterOrderId, int limit) {
        return mapper.findRefundReviews(afterOrderId, limit).stream().map(this::toEntity).toList();
    }
}
